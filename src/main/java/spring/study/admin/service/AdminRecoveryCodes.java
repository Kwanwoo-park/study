package spring.study.admin.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.entity.AdminRecoveryCode;
import spring.study.admin.repository.AdminRecoveryCodeRepository;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.dto.PasswordChangedEvent;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AdminRecoveryCodes {
    public static final int BATCH_SIZE = 10;
    private final SecureRandom random = new SecureRandom();
    private final AdminRecoveryCodeRepository codes;
    private final EntityManager database;
    private final MemberService members;
    private final RefreshTokenService sessions;
    private final EmailVerificationService verification;
    private final RequestRateLimiter limits;
    private final ApplicationEventPublisher events;

    public enum Action { ISSUED, REVOKED, USED }
    public record Notice(Long memberId, String email, Action action) {}
    public record Batch(List<String> codes, Instant issuedAt) {
        @Override public String toString() { return "Batch[redacted]"; }
    }

    @Transactional(readOnly = true)
    public AdminRecoveryCodeRepository.Status status(Long memberId) {
        return codes.status(memberId);
    }

    @Transactional(readOnly = true)
    public boolean available(Long memberId) {
        return codes.existsByMemberIdAndUsedAtIsNull(memberId);
    }

    @Transactional
    public Batch issue(Long memberId, String sessionId) {
        Member member = lockOwner(memberId, sessionId);
        codes.discard(memberId);
        var now = Instant.now();
        var batch = new ArrayList<String>(BATCH_SIZE);
        for (int i = 0; i < BATCH_SIZE; i++) {
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            String code = HexFormat.of().withUpperCase().formatHex(bytes);
            database.persist(new AdminRecoveryCode(member, digest(memberId, code), now));
            batch.add(String.join("-", code.substring(0, 8), code.substring(8, 16),
                    code.substring(16, 24), code.substring(24)));
        }
        events.publishEvent(new Notice(memberId, member.getEmail(), Action.ISSUED));
        return new Batch(List.copyOf(batch), now);
    }

    @Transactional
    public void revoke(Long memberId, String sessionId) {
        Member member = lockOwner(memberId, sessionId);
        if (codes.discard(memberId) > 0)
            events.publishEvent(new Notice(memberId, member.getEmail(), Action.REVOKED));
    }

    private Member lockOwner(Long memberId, String sessionId) {
        Member member = members.findByIdForUpdate(memberId).orElseThrow(AdminRecoveryCodes::denied);
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked()
                || !sessions.isSessionValid(sessionId, memberId)) throw denied();
        limits.check(RateLimit.RECOVERY_MANAGEMENT, RateLimit.member(memberId));
        return member;
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 로그인이 필요합니다.");
    }

    // AdminLogin holds the member lock. Consumption, session revocation and replacement login commit together.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recover(Member member, String input) {
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked() || input == null || input.length() > 64)
            return false;
        String code = input.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        Long id = member.getId();
        if (!code.matches("[0-9A-F]{32}") || codes.consume(id, digest(id, code), Instant.now()) != 1) return false;
        sessions.revoke(id);
        verification.clearPasswordProofs(id, member.getEmail());
        events.publishEvent(new Notice(id, member.getEmail(), Action.USED));
        return true;
    }

    private String digest(Long memberId, String code) {
        return RateLimit.digest("admin-recovery:v1:" + memberId + ":" + code);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void passwordChanged(PasswordChangedEvent event) {
        codes.discard(event.memberId());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void roleRemoved(MemberService.AdminRoleRemoved event) {
        codes.discard(event.memberId());
    }
}

package spring.study.admin.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.dto.RecoveryCodeStatus;
import spring.study.admin.entity.AdminRecoveryCode;
import spring.study.admin.repository.AdminRecoveryCodeRepository;
import spring.study.common.component.RateLimit;
import spring.study.member.dto.AdminRoleRemoved;
import spring.study.member.dto.PasswordChangedEvent;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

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
    private final ApplicationEventPublisher events;

    public enum Action { ISSUED, REVOKED, USED }
    public record Notice(Long memberId, String email, Action action) {}
    public record Batch(List<String> codes, Instant issuedAt) {
        @Override public String toString() { return "Batch[redacted]"; }
    }

    @Transactional(readOnly = true)
    public RecoveryCodeStatus status(Long memberId) {
        return codes.status(memberId);
    }

    @Transactional(readOnly = true)
    public boolean available(Long memberId) {
        return codes.existsByMemberIdAndUsedAtIsNull(memberId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Batch issue(Member member) {
        Long memberId = member.getId();
        codes.discard(memberId);
        Instant now = Instant.now();
        ArrayList<String> batch = new ArrayList<>(BATCH_SIZE);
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

    @Transactional(propagation = Propagation.MANDATORY)
    public void revoke(Member member) {
        Long memberId = member.getId();
        if (codes.discard(memberId) > 0)
            events.publishEvent(new Notice(memberId, member.getEmail(), Action.REVOKED));
    }

    // AdminLogin holds the member lock. Consumption, session revocation and replacement login commit together.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recover(Member member, String input) {
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked() || input == null || input.length() > 64)
            return false;
        String code = input.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        Long id = member.getId();
        if (!code.matches("[0-9A-F]{32}") || codes.consume(id, digest(id, code), Instant.now()) != 1) return false;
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
    public void roleRemoved(AdminRoleRemoved event) {
        codes.discard(event.memberId());
    }
}

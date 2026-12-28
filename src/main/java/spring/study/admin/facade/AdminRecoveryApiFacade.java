package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.dto.RecoveryCodeStatus;
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.admin.service.AdminTotp;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.mail.entity.SecurityMail;
import spring.study.mail.service.EmailVerificationService;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AdminRecoveryApiFacade {
    private final MemberService members;
    private final RefreshTokenService sessions;
    private final RequestRateLimiter limits;
    private final AdminRecoveryCodes recovery;
    private final AdminTotp totp;
    private final EmailVerificationService verification;
    private final SecurityMailQueue notices;

    public record Status(boolean recent, boolean totpEnabled, boolean totpConfigured,
                         long remaining, Instant issuedAt, Instant lastUsedAt) {}

    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponses.Payload<Status>> status(Long id, boolean recent) {
        RecoveryCodeStatus codes = recovery.status(id);
        return ApiResponses.object(new Status(recent, totp.enabled(id), totp.configured(),
                codes.getRemaining(), codes.getIssuedAt(), codes.getLastUsedAt()));
    }

    @Transactional
    public AdminRecoveryCodes.Batch issue(Long id, String session) {
        return recovery.issue(lockOwner(id, session));
    }

    @Transactional
    public void revoke(Long id, String session) {
        recovery.revoke(lockOwner(id, session));
    }

    @Transactional
    public AdminTotp.Enrollment begin(Long id, String session) {
        enrollmentOwner(id, session);
        return totp.begin(id, session);
    }

    @Transactional
    public void confirm(Long id, String session, String code) {
        Member owner = enrollmentOwner(id, session);
        totp.confirm(id, session, code);
        revokeCredentials(id, owner.getEmail());
        notices.enqueue(id, SecurityMail.Kind.TOTP_ENABLED);
    }

    @Transactional
    public void disable(Long id, String session) {
        Member owner = lockOwner(id, session);
        totp.disable(id);
        revokeCredentials(id, owner.getEmail());
        notices.enqueue(id, SecurityMail.Kind.TOTP_DISABLED);
    }

    // The login transaction must revoke existing sessions before issuing a replacement.
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onRecovery(AdminRecoveryCodes.Notice notice) {
        if (notice.action() == AdminRecoveryCodes.Action.USED)
            revokeCredentials(notice.memberId(), notice.email());
    }

    private void revokeCredentials(Long id, String email) {
        sessions.revoke(id);
        verification.clearPasswordProofs(id, email);
    }

    private Member enrollmentOwner(Long id, String session) {
        Member owner = lockOwner(id, session);
        if (totp.enabled(id)) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 인증 앱이 등록되어 있습니다.");
        if (!recovery.available(id)) throw new ResponseStatusException(HttpStatus.CONFLICT, "먼저 복구 코드를 발급해 보관하세요.");
        return owner;
    }

    private Member lockOwner(Long id, String session) {
        Member owner = members.findByIdForUpdate(id).orElseThrow(AdminRecoveryApiFacade::denied);
        if (owner.getRole() != Role.ADMIN || owner.isAccessBlocked()
                || !sessions.isSessionValid(session, id)) throw denied();
        limits.check(RateLimit.RECOVERY_MANAGEMENT, RateLimit.member(id));
        return owner;
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 로그인이 필요합니다.");
    }
}

package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.jwt.dto.SecurityNotice;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.dto.PasswordChangedEvent;

@Component
@RequiredArgsConstructor
public class PasswordChangeSecurity {
    private final RefreshTokenService sessions;
    private final EmailVerificationService verification;
    private final ApplicationEventPublisher events;

    // Synchronous: a failed revocation must roll back the password change.
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeSessions(PasswordChangedEvent member) {
        sessions.revoke(member.memberId());
        verification.clearPasswordProofs(member.memberId(), member.email());
        events.publishEvent(new SecurityNotice(member.memberId(), member.email(), null));
    }
}

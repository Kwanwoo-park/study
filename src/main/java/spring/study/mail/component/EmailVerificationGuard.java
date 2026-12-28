package spring.study.mail.component;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import spring.study.mail.entity.EmailVerificationAttempt;
import spring.study.mail.repository.EmailVerificationAttemptRepository;

import java.time.Instant;
import java.util.List;

@Component
@RequiredArgsConstructor
public class EmailVerificationGuard {
    private final EmailVerificationAttemptRepository attempts;

    public void requireAllowedForSend(String emailDigest, String emailAddress) {
        EmailVerificationAttempt attempt = attempts.findById(emailDigest).orElse(null);
        if (attempt == null || attempt.getBlockedAt() == null) return;
        if (attempt.getBlockedEmail() == null) block(emailDigest, emailAddress);
        throw blockedEmail();
    }

    public void block(String emailDigest, String emailAddress) {
        attempts.block(emailDigest, Instant.now(), emailAddress);
    }

    public List<EmailVerificationAttempt> listBlocked() {
        return attempts.findAllByBlockedAtIsNotNullOrderByBlockedAtDesc();
    }

    public boolean isBlocked(String emailDigest) {
        return attempts.existsByEmailDigestAndBlockedAtIsNotNull(emailDigest);
    }

    public void requireAllowed(String emailDigest) {
        if (isBlocked(emailDigest)) throw blockedEmail();
    }

    private ResponseStatusException blockedEmail() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "이메일 인증이 영구 차단되었습니다.");
    }
}

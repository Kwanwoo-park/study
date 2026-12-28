package spring.study.mail.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.common.web.ApiResponses;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class MailApiFacade {
    private final EmailVerificationService verificationService;
    private final RequestRateLimiter limits;

    public ResponseEntity<Map<String, Object>> confirm(String email, String browserSessionId) {
        limits.check(RateLimit.SEND_CODE, RateLimit.email(email));
        verificationService.send(EmailVerificationPurpose.EMAIL, email, email, browserSessionId);

        return ApiResponses.ok(Map.of(
                "status", "ok",
                "expiresInSeconds", EmailVerificationService.CODE_TTL.toSeconds(),
                "resendAfterSeconds", EmailVerificationService.RESEND_COOLDOWN.toSeconds()
        ));
    }

    public ResponseEntity<Map<String, Object>> verify(String email, String code, String browserSessionId) {
        limits.check(RateLimit.VERIFY_CODE, RateLimit.email(email));
        String token = verificationService.verify(EmailVerificationPurpose.EMAIL, email, email, code, browserSessionId);

        return ApiResponses.ok(Map.of(
                "verificationToken", token,
                "status", "ok",
                "expiresInSeconds", EmailVerificationService.CODE_TTL.toSeconds()
        ));
    }
}

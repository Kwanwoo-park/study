package spring.study.payment;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.BusinessResponse;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.mail.service.EmailVerificationService;

import java.util.Map;

@RestControllerAdvice
@Order(-1)
@RequiredArgsConstructor
public class PaymentApprovalAdvice {
    private final EmailVerificationService mail;
    private final RequestRateLimiter limits;

    // Send only once the unapproved transaction has rolled back and released the account locks.
    @ExceptionHandler(PaymentApproval.Required.class)
    public ResponseEntity<?> challenge(PaymentApproval.Required pending, HttpServletRequest request) {
        try {
            limits.check(RateLimit.PAYMENT_SEND, RateLimit.member(pending.owner));
            mail.sendPayment(pending.owner.toString(), pending.email, pending.binding, pending.details);
        } catch (RateLimitExceeded limited) {
            limited.mark(request);
            return ResponseEntity.status(429).cacheControl(CacheControl.noStore()).header(HttpHeaders.RETRY_AFTER, limited.retryAfter())
                    .body(Map.of("result", -429, "message", limited.getMessage()));
        } catch (ResponseStatusException denied) {
            return ResponseEntity.status(denied.getStatusCode()).cacheControl(CacheControl.noStore())
                    .body(Map.of("result", -1, "message", "이메일 인증을 사용할 수 없어 거래가 취소됐습니다."));
        } catch (RuntimeException unavailable) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                    .body(Map.of("result", -1, "message", "승인 메일을 보낼 수 없어 거래가 취소됐습니다."));
        }
        return BusinessResponse.PAYMENT_APPROVAL.expected(ResponseEntity.status(428).cacheControl(CacheControl.noStore())
                .body(Map.of("code", "PAYMENT_APPROVAL", "result", -428,
                        "message", pending.details + "\n이메일로 받은 승인번호 6자리를 5분 안에 입력해 주세요.")));
    }
}

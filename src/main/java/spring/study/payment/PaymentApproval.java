package spring.study.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.mail.component.EmailCodeVerifier;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.member.entity.Member;

import java.util.Objects;

/** Checks server-resolved values under the same locks as the actual ledger mutation. */
@Component
public class PaymentApproval {
    public static final String HEADER = "X-Study-Payment-Code";
    private final long threshold;
    private final EmailCodeVerifier codes;
    private final RequestRateLimiter limits;

    public PaymentApproval(@Value("${security.payment.approval-amount:100000}") long threshold,
                           EmailCodeVerifier codes, RequestRateLimiter limits) {
        if (threshold <= 0) throw new IllegalArgumentException("Invalid payment approval threshold");
        this.threshold = threshold;
        this.codes = codes;
        this.limits = limits;
    }

    public void payment(Member owner, String source, Member recipient, String target, long amount,
                        String description, String reference) {
        if (amount < threshold) {
            rejectUnexpectedCode();
        } else {
            String destination = description.equals("계좌 이체") ? target
                    : Objects.toString(recipient.getName(), "회원").replaceAll("[\\p{Cc}\\p{Cf}]", "") + " (계좌 끝 " + tail(target) + ")";
            String details = description + " · 출금 계좌 끝 " + tail(source)
                    + " · 받는 곳 " + destination + " · " + PaymentTransfer.won(amount);
            require(owner, details, "payment", source, recipient.getId(), target, amount, description, reference);
        }
        limits.check(RateLimit.TRANSFER, RateLimit.member(owner.getId()));
    }

    public void payout(Member owner, String description, String previous, String account, long revision) {
        if (Objects.equals(previous, account)) {
            rejectUnexpectedCode();
            return;
        }
        String details = description + (account == null ? " · 계좌 연결 해제" : " · 새 정산 계좌 " + account);
        require(owner, details, "payout", description, previous, account, revision);
    }

    private static String tail(String number) { return number.substring(Math.max(0, number.length()-4)); }

    private void rejectUnexpectedCode() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context
                && context.getRequest().getHeader(HEADER) != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "거래 내용이 변경됐습니다. 다시 확인해 주세요.");
    }

    private void require(Member owner, String details, Object... fields) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context)
                || !(context.getRequest().getAttribute(JwtAuthenticationFilter.SESSION_ID) instanceof String session)
                || session.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        StringBuilder binding = new StringBuilder().append(owner.getId()).append('/').append(session)
                .append('/').append(RateLimit.email(owner.getEmail()));
        for (Object field : fields) {
            String value = Objects.toString(field, "");
            binding.append('/').append(value.length()).append(':').append(value);
        }
        String key = RateLimit.digest(binding.toString());
        String code = context.getRequest().getHeader(HEADER);
        if (code == null) throw new Required(owner.getId(), owner.getEmail(), key, details);
        limits.check(RateLimit.PAYMENT_VERIFY, RateLimit.member(owner.getId()));
        if (!code.matches("[0-9]{6}")) throw new IllegalArgumentException("거래 승인번호 6자리를 확인해 주세요.");
        codes.verifyCode(EmailVerificationPurpose.PAYMENT, owner.getId().toString(), owner.getEmail(), code, key);
    }

    static final class Required extends RuntimeException {
        final Long owner;
        final String email, binding, details;
        Required(Long owner, String email, String binding, String details) {
            super("Payment approval required", null, false, false);
            this.owner = owner;
            this.email = email;
            this.binding = binding;
            this.details = details;
        }
    }
}

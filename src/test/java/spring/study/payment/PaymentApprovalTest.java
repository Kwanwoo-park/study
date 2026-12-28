package spring.study.payment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountType;
import spring.study.account.repository.AccountRepository;
import spring.study.account.service.AccountService;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.component.RateLimit;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.mail.component.EmailCodeVerifier;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class PaymentApprovalTest {
    private final Member user = Member.builder().id(1L).email("buyer@example.test").build();
    private final Member seller = Member.builder().id(2L).name("판매자").build();
    private final EmailCodeVerifier codes = mock(EmailCodeVerifier.class);
    private final EmailVerificationService mail = mock(EmailVerificationService.class);
    private final RequestRateLimiter limits = mock(RequestRateLimiter.class);
    private final PaymentApproval approval = new PaymentApproval(100_000, codes, limits);
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @AfterEach
    void cleanup() { RequestContextHolder.resetRequestAttributes(); }

    private void pay(String target, long amount) {
        approval.payment(user, "123456789", seller, target, amount, "유료 게시글 #1", "1");
    }

    @Test
    void thresholdRequiresApprovalBoundToSessionAmountAndDestination() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        pay("222", 99_999);
        assertThatThrownBy(() -> pay("222", 100_000)).isInstanceOf(ResponseStatusException.class);
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "current");
        PaymentApproval.Required pending = assertThrows(PaymentApproval.Required.class, () -> pay("222", 100_000));
        verifyNoInteractions(mail, codes);
        verify(limits).check(RateLimit.TRANSFER, RateLimit.member(1L));
        ResponseEntity<?> response = new PaymentApprovalAdvice(mail, limits).challenge(pending, request);
        assertThat(response.getStatusCode().value()).isEqualTo(428);
        assertThat(response.getBody().toString()).contains("PAYMENT_APPROVAL", "6789", "판매자")
                .doesNotContain(user.getEmail(), pending.binding, "123456789");
        verify(mail).sendPayment("1", user.getEmail(), pending.binding, pending.details);
        assertThat(assertThrows(PaymentApproval.Required.class, () -> pay("223", 100_000)).binding)
                .isNotEqualTo(pending.binding);
        assertThat(assertThrows(PaymentApproval.Required.class, () -> pay("222", 100_001)).binding)
                .isNotEqualTo(pending.binding);
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "other");
        assertThat(assertThrows(PaymentApproval.Required.class, () -> pay("222", 100_000)).binding)
                .isNotEqualTo(pending.binding);
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "current");
        request.addHeader(PaymentApproval.HEADER, "012345");
        assertThatThrownBy(() -> pay("222", 99_999)).isInstanceOf(ResponseStatusException.class);
        pay("222", 100_000);
        verify(limits, times(2)).check(RateLimit.TRANSFER, RateLimit.member(1L));
        verify(codes).verifyCode(EmailVerificationPurpose.PAYMENT, "1", user.getEmail(), "012345", pending.binding);
    }

    @Test
    void pendingAndInvalidTransactionsDoNotMoveMoney() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "current");
        AccountService accounts = new AccountService(mock(AccountRepository.class), approval);
        Account source = Account.builder().member(user).account("111").name("출금")
                .accountType(AccountType.DEPOSIT_WITHDRAWAL).amount(100_000L).build();
        Account target = Account.builder().member(seller).account("222").name("정산")
                .accountType(AccountType.DEPOSIT_WITHDRAWAL).amount(0L).build();
        LocalDateTime now = LocalDateTime.now();
        assertThrows(IllegalArgumentException.class, () -> accounts.tranAccount(source, target, 200_000L, now, "key"));
        assertThrows(PaymentApproval.Required.class, () -> accounts.tranAccount(source, target, 100_000L, now, "key"));
        assertThrows(PaymentApproval.Required.class, () -> accounts.pay(source, user, target, seller, 100_000, "구매", "1"));
        assertThat(source.getAmount()).isEqualTo(100_000L);
        assertThat(target.getAmount()).isZero();
        verifyNoInteractions(mail, codes, limits);
    }

    @Test
    void payoutChangeRequiresApprovalEvenWithoutAnAmount() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "current");
        approval.payout(user, "후원", "12", "12", 0);
        assertThatThrownBy(() -> approval.payout(user, "후원", "12", "34", 0))
                .isInstanceOf(PaymentApproval.Required.class);
        assertThatThrownBy(() -> approval.payout(user, "후원", "12", null, 0))
                .isInstanceOf(PaymentApproval.Required.class);
    }
}

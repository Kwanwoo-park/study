package spring.study.jwt.component;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.admin.service.AdminTotp;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.controller.AdminLoginController;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.service.JwtCookieService;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminLoginTest {
    private final Member admin = Member.builder().id(9L).email("admin@example.test").role(Role.ADMIN).pwd("hash").build();
    private final EmailVerificationService mail = mock(EmailVerificationService.class);
    private final LoginSessions sessions = mock(LoginSessions.class);
    private final RequestRateLimiter limits = mock(RequestRateLimiter.class);
    private final AdminTotp totp = mock(AdminTotp.class);
    private final AdminRecoveryCodes recovery = mock(AdminRecoveryCodes.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final Map<String, String> store = new HashMap<>();
    private AdminLogin login;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        doAnswer(call -> store.put(call.getArgument(0), call.getArgument(1)))
                .when(values).set(anyString(), anyString(), eq(EmailVerificationService.CODE_TTL));
        when(values.get(anyString())).thenAnswer(call -> store.get((String) call.getArgument(0)));
        when(values.getAndDelete(anyString())).thenAnswer(call -> store.remove((String) call.getArgument(0)));
        var members = mock(MemberService.class);
        when(members.findByIdForUpdate(9L)).thenReturn(Optional.of(admin));
        when(members.updateLastLoginTime(9L)).thenReturn(admin);
        login = new AdminLogin(redis, mail, limits, members, sessions, new JwtCookieService(),
                mock(OnlineUserService.class), recovery, totp);
    }

    @Test
    void noSessionBeforeProofAndWebChallengeCannotBeRedeemedOnMobileOrTwice() {
        assertThat(login.web(admin, response).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        var ticket = response.getCookie("study_admin_challenge");
        assertThat(ticket.isHttpOnly()).isTrue();
        var controller = new AdminLoginController(login);
        verify(limits).check(RateLimit.SEND_CODE, RateLimit.email(admin.getEmail()));
        verify(mail).send(EmailVerificationPurpose.ADMIN_LOGIN, "9", admin.getEmail(), ticket.getValue());
        var model = new ExtendedModelMap();
        assertThat(controller.page(ticket.getValue(), response, model)).isEqualTo("member/admin-code");
        assertThat(model.get("recoveryAvailable")).isEqualTo(false);
        assertThat(controller.page("", response, model)).isEqualTo("redirect:/member/login");
        request.setCookies(ticket);
        var proof = new AdminLogin.Proof(ticket.getValue(), "012345");
        assertThatThrownBy(() -> login.finishMobile(proof, request)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(sessions);
        assertThat(login.finishWeb(proof, request, response).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(mail).verifyAdminLogin("9", admin.getEmail(), "012345", ticket.getValue());
        assertThatThrownBy(() -> login.finishWeb(proof, request, response)).isInstanceOf(ResponseStatusException.class);
        verify(sessions).completeWeb(eq(admin), eq(request), eq(response), any());
        verifyNoMoreInteractions(sessions);
    }

    @Test
    void onlyWrongEmailProofsCountTowardsTheAdminLimit() {
        login.web(admin, response);
        request.setCookies(response.getCookie("study_admin_challenge"));
        var wrong = new ResponseStatusException(HttpStatus.BAD_REQUEST);
        doThrow(wrong).when(mail).verifyAdminLogin(eq("9"), eq(admin.getEmail()), eq("123456"), anyString());
        assertThatThrownBy(() -> login.finishWeb(new AdminLogin.Proof(null, "123456"), request, response))
                .isSameAs(wrong);
        verifyNoInteractions(sessions);
        assertThat(login.finishWeb(new AdminLogin.Proof(null, "234567"), request, response).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(limits, times(2)).requireAvailable(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        verify(limits).check(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        verify(limits, never()).check(eq(RateLimit.VERIFY_CODE), anyString());
    }

    @Test
    void mailOutageRequiresPreissuedCodeAndLatestFirstFactorAndKeepsAttemptLimit() {
        doThrow(new EmailVerificationService.DeliveryFailure(new Exception()))
                .when(mail).send(any(), any(), any(), any());
        assertThatThrownBy(() -> login.mobile(admin)).isInstanceOf(ResponseStatusException.class);
        assertThat(store).isEmpty();
        when(recovery.available(9L)).thenReturn(true);
        var body = mobileChallenge();
        assertThat(body).containsEntry("emailSent", false).containsEntry("recoveryAvailable", true);
        login.web(admin, response);
        var ticket = response.getCookie("study_admin_challenge");
        request.setCookies(ticket);
        assertThat(login.webOptions(ticket.getValue())).isEqualTo(AdminLogin.Options.RECOVERY);
        String code = "A".repeat(32);
        var proof = new AdminLogin.Proof((String) body.get("challenge"), code);
        assertThatThrownBy(() -> login.finishMobile(proof, request)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> login.finishWeb(new AdminLogin.Proof(null, "012345"), request, response))
                .isInstanceOf(ResponseStatusException.class);
        verify(mail, never()).verifyAdminLogin(any(), any(), any(), any());
        assertThatThrownBy(() -> login.finishWeb(proof, request, response)).isInstanceOf(ResponseStatusException.class);
        when(recovery.recover(admin, code)).thenReturn(true);
        verify(limits, times(2)).check(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        doThrow(new RateLimitExceeded(30)).doNothing().when(limits).requireAvailable(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        assertThatThrownBy(() -> login.finishWeb(proof, request, response)).isInstanceOf(RateLimitExceeded.class);
        verifyNoInteractions(sessions);
        assertThat(login.finishWeb(proof, request, response).getBody()).isEqualTo(Map.of("result", 1, "recovered", true));
        assertThatThrownBy(() -> login.finishWeb(proof, request, response)).isInstanceOf(ResponseStatusException.class);
        verify(sessions).completeWeb(eq(admin), eq(request), eq(response), any());
        verifyNoMoreInteractions(sessions);
    }

    @Test
    void mailLimitsAllowOnlyPreissuedRecoveryAndNeverSkipProof() {
        var limited = new RateLimitExceeded(30);
        doThrow(limited).doThrow(limited).doNothing().when(limits)
                .check(RateLimit.SEND_CODE, RateLimit.email(admin.getEmail()));
        assertThatThrownBy(() -> login.mobile(admin)).isSameAs(limited);
        assertThat(store).isEmpty();
        when(recovery.available(9L)).thenReturn(true);
        assertThat(mobileChallenge()).containsEntry("emailSent", false).containsEntry("recoveryAvailable", true);
        verifyNoInteractions(mail);
        doThrow(limited).when(mail).send(any(), any(), any(), any());
        login.web(admin, response);
        var ticket = response.getCookie("study_admin_challenge");
        assertThat(login.webOptions(ticket.getValue())).isEqualTo(AdminLogin.Options.RECOVERY);
        request.setCookies(ticket);
        var digits = new AdminLogin.Proof(null, "012345");
        assertThatThrownBy(() -> login.finishWeb(digits, request, response)).isInstanceOf(ResponseStatusException.class);
        verify(mail, never()).verifyAdminLogin(any(), any(), any(), any());
        verifyNoInteractions(sessions);
    }

    @Test
    void enrolledAdminUsesAuthenticatorOrBackupAndCannotRedeemAnOldEmailChallenge() {
        login.web(admin, response);
        request.setCookies(response.getCookie("study_admin_challenge"));
        when(totp.enabled(9L)).thenReturn(true);
        var proof = new AdminLogin.Proof(null, "012345");
        assertThatThrownBy(() -> login.finishWeb(proof, request, response)).isInstanceOf(ResponseStatusException.class);
        verify(mail, never()).verifyAdminLogin(any(), any(), any(), any());
        clearInvocations(mail, limits);
        when(recovery.available(9L)).thenReturn(true);
        var ticket = login.mobile(admin);
        assertThat(((Map<?, ?>) ticket.getBody()).get("authenticator")).isEqualTo(true);
        var browser = new MockHttpServletResponse();
        login.web(admin, browser);
        request.setCookies(browser.getCookie("study_admin_challenge"));
        when(totp.verify(9L, "012345")).thenReturn(AdminTotp.Verification.INVALID);
        assertThatThrownBy(() -> login.finishWeb(proof, request, browser)).isInstanceOf(ResponseStatusException.class);
        verify(limits).check(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        when(totp.verify(9L, "012345")).thenReturn(AdminTotp.Verification.ACCEPTED);
        login.finishWeb(proof, request, browser);
        verify(sessions).completeWeb(eq(admin), eq(request), eq(browser), any());
        verifyNoInteractions(mail);
        verify(limits, times(2)).requireAvailable(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        verifyNoMoreInteractions(limits);
    }

    @Test
    void registrationCodeCannotLogInOrUseUpAttemptsAndNextCodeWorksOnSameChallenge() {
        when(totp.enabled(9L)).thenReturn(true);
        when(totp.verify(9L, "123456")).thenReturn(AdminTotp.Verification.ALREADY_USED);
        when(totp.verify(9L, "234567")).thenReturn(AdminTotp.Verification.ACCEPTED);
        login.web(admin, response);
        request.setCookies(response.getCookie("study_admin_challenge"));
        var enrolled = new AdminLogin.Proof(null, "123456");
        assertThatThrownBy(() -> login.finishWeb(enrolled, request, response))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.getReason()).contains("번호가 바뀌면");
                });
        verifyNoInteractions(sessions);
        var next = new AdminLogin.Proof(null, "234567");
        assertThat(login.finishWeb(next, request, response).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(sessions).completeWeb(eq(admin), eq(request), eq(response), any());
        verify(limits, times(2)).requireAvailable(RateLimit.ADMIN_VERIFY, RateLimit.member(9L));
        verifyNoMoreInteractions(limits);
        verifyNoInteractions(mail);
    }

    @Test
    void mobileRecoveryWorksWithBlockedDeliveryButNotWithChangedPasswordOrRevokedRole() {
        when(recovery.available(9L)).thenReturn(true);
        var first = mobileChallenge();
        assertThat(first).containsEntry("emailSent", true).containsEntry("recoveryAvailable", true);
        String code = "B".repeat(32);
        admin.changePwd("new hash");
        assertThatThrownBy(() -> login.finishMobile(new AdminLogin.Proof((String) first.get("challenge"), code), request))
                .isInstanceOf(ResponseStatusException.class);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(mail).send(any(), any(), any(), any());
        var blocked = mobileChallenge();
        assertThat(blocked).containsEntry("emailSent", false);
        var proof = new AdminLogin.Proof((String) blocked.get("challenge"), code);
        admin.changeRole(Role.USER);
        assertThatThrownBy(() -> login.finishMobile(proof, request)).isInstanceOf(ResponseStatusException.class);
        verify(recovery, never()).recover(any(), any());
        verifyNoInteractions(sessions);
        admin.changeRole(Role.ADMIN);
        var current = new AdminLogin.Proof((String) mobileChallenge().get("challenge"), code);
        when(recovery.recover(admin, code)).thenReturn(true);
        when(sessions.completeMobile(eq(admin), any())).thenReturn(
                new AuthenticationTokens("access", "refresh", Instant.now(), Instant.now()));
        assertThat(login.finishMobile(current, request).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThatThrownBy(() -> login.finishMobile(current, request)).isInstanceOf(ResponseStatusException.class);
        verify(sessions).completeMobile(eq(admin), any());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mobileChallenge() {
        return (Map<String, Object>) login.mobile(admin).getBody();
    }
}

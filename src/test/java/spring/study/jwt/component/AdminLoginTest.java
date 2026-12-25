package spring.study.jwt.component;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.controller.AdminLoginController;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminLoginTest {
    @Test
    @SuppressWarnings("unchecked")
    void noSessionBeforeProofAndWebChallengeCannotBeRedeemedOnMobileOrTwice() {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var members = mock(MemberService.class);
        var mail = mock(EmailVerificationService.class);
        var sessions = mock(LoginSessions.class);
        var login = new AdminLogin(redis, mail, mock(RequestRateLimiter.class), members,
                sessions, new JwtCookieService(), mock(OnlineUserService.class));
        var admin = Member.builder().id(9L).email("admin@example.test").role(Role.ADMIN).build();
        var response = new MockHttpServletResponse();
        assertThat(login.web(admin, response).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        var ticket = response.getCookie("study_admin_challenge");
        assertThat(ticket.isHttpOnly()).isTrue();
        var controller = new AdminLoginController(login);
        assertThat(controller.page(ticket.getValue(), response)).isEqualTo("member/admin-code");
        assertThat(controller.page("", response)).isEqualTo("redirect:/member/login");
        var key = "auth:admin:web:" + ticket.getValue();
        verify(mail).send(EmailVerificationPurpose.ADMIN_LOGIN, "9", admin.getEmail(), ticket.getValue());
        verify(values).set(key, "9", EmailVerificationService.CODE_TTL);
        when(values.get(key)).thenReturn("9", (String) null);
        when(values.getAndDelete(key)).thenReturn("9");
        when(members.findByIdForUpdate(9L)).thenReturn(Optional.of(admin));
        when(members.updateLastLoginTime(9L)).thenReturn(admin);
        var request = new MockHttpServletRequest();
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
}

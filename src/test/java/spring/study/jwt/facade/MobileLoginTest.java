package spring.study.jwt.facade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.LoginSessions;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.MobileAuthResponse;
import spring.study.jwt.dto.MobileOAuthExchangeRequest;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MobileLoginTest {
    private static final String IP = "192.0.2.9";
    private static final String EMAIL = "member@example.test";

    @Mock private LoginSessions sessions;
    @Mock private MemberService members;
    @Mock private OnlineUserService online;
    @Mock private PasswordLoginGuard guard;
    @Mock private MobileOAuthCodeService codes;
    @InjectMocks private MobileAuthFacade password;
    @InjectMocks private MobileOAuthFacade oauth;

    @Test
    void passwordLoginIssuesTokensForTheUpdatedMemberOnce() {
        var request = MemberRequestDto.builder().email(EMAIL).password("example").build();
        when(guard.authenticate(EMAIL, request.getPassword(), IP)).thenReturn(Member.builder().id(1L).build());
        var expected = expectSession();

        var response = password.login(request, IP);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
        verifyLogin();
    }

    @Test
    void oauthExchangeIssuesTokensForTheUpdatedMemberOnce() {
        when(members.findById(1L)).thenReturn(Member.builder().id(1L).email(EMAIL).build());
        when(codes.consume("single-use")).thenReturn(Optional.of(1L));
        var expected = expectSession();

        var response = oauth.exchange(new MobileOAuthExchangeRequest("single-use"), IP);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
        verifyLogin();
    }

    @Test
    void anExpiredCodeDoesNotCreateASession() {
        when(codes.consume("expired")).thenReturn(Optional.empty());
        var response = oauth.exchange(new MobileOAuthExchangeRequest("expired"), IP);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(members, sessions, online);
    }

    private MobileAuthResponse expectSession() {
        var updated = Member.builder().id(1L).email(EMAIL).build();
        var tokens = new AuthenticationTokens("access", "refresh", Instant.ofEpochSecond(900), Instant.ofEpochSecond(3600));
        when(members.updateLastLoginTime(1L)).thenReturn(updated);
        when(sessions.startMobile(updated, IP)).thenReturn(tokens);
        return new MobileAuthResponse(updated, tokens);
    }

    private void verifyLogin() {
        verify(members).updateLastLoginTime(1L);
        verify(sessions).startMobile(any(Member.class), eq(IP));
        verify(online).markMobileActive(1L);
    }
}

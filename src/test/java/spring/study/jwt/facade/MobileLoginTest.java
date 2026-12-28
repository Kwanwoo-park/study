package spring.study.jwt.facade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.common.service.JwtManager;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.AdminLogin;
import spring.study.jwt.component.LoginSessions;
import spring.study.jwt.component.SessionRenewal;
import spring.study.jwt.controller.MobileAuthController;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.MobileAuthRequest;
import spring.study.jwt.dto.MobileAuthResponse;
import spring.study.jwt.dto.MobileOAuthExchangeRequest;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class MobileLoginTest {
    private static final String IP = "192.0.2.9";
    private static final String EMAIL = "member@example.test";

    @Mock private LoginSessions sessions;
    @Mock private MemberService members;
    @Mock private OnlineUserService online;
    @Mock private PasswordLoginGuard guard;
    @Mock private MobileOAuthCodeService codes;
    @Mock private AdminLogin adminLogin;
    @Mock private SessionRenewal renewal;
    @Spy private JwtCookieService cookies;
    @InjectMocks private MobileAuthApiFacade auth;

    @Test
    void passwordLoginIssuesTokensForTheUpdatedMemberOnce() {
        MemberRequestDto request = MemberRequestDto.builder().email(EMAIL).password("example").build();
        when(guard.authenticate(EMAIL, request.getPassword(), IP)).thenReturn(Member.builder().id(1L).build());
        MobileAuthResponse expected = expectSession();

        ResponseEntity<?> response = auth.login(request, IP);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
        verifyLogin();
    }

    @Test
    void oauthExchangeIssuesTokensForTheUpdatedMemberOnce() {
        when(members.findById(1L)).thenReturn(Member.builder().id(1L).email(EMAIL).build());
        when(codes.consume("single-use")).thenReturn(Optional.of(1L));
        MobileAuthResponse expected = expectSession();

        ResponseEntity<?> response = auth.exchange(new MobileOAuthExchangeRequest("single-use"), IP);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
        verifyLogin();
    }

    @Test
    void oauthRoutesStillRedirectSupportedProvidersAndRejectExpiredCodes() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MobileAuthController(auth, mock(JwtManager.class))).build();
        mvc.perform(get("/api/mobile/auth/oauth/google"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/oauth2/authorization/google"))
                .andExpect(cookie().value(JwtCookieService.MOBILE_OAUTH_COOKIE, "1"));
        mvc.perform(get("/api/mobile/auth/oauth/unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(cookie().doesNotExist(JwtCookieService.MOBILE_OAUTH_COOKIE));
        when(codes.consume("expired")).thenReturn(Optional.empty());
        mvc.perform(post("/api/mobile/auth/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"expired"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(-1));
        verifyNoInteractions(members, sessions, online);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void bothLoginMethodsRequireAdminVerificationBeforeStartingASession(boolean oauth) {
        Member admin = Member.builder().id(1L).email(EMAIL).role(Role.ADMIN).build();
        ResponseEntity<Object> challenge = ResponseEntity.accepted().build();
        doReturn(challenge).when(adminLogin).mobile(admin);

        ResponseEntity<?> response;
        if (oauth) {
            when(codes.consume("single-use")).thenReturn(Optional.of(1L));
            when(members.findById(1L)).thenReturn(admin);
            response = auth.exchange(new MobileOAuthExchangeRequest("single-use"), IP);
        } else {
            when(guard.authenticate(EMAIL, "example", IP)).thenReturn(admin);
            response = auth.login(MemberRequestDto.builder().email(EMAIL).password("example").build(), IP);
        }

        assertThat(response).isSameAs(challenge);
        verify(members, never()).updateLastLoginTime(any());
        verifyNoInteractions(sessions, online);
    }

    @Test
    void changedRoleRevokesThePreviousMobileSessionBeforeRotation() {
        TokenClaims claims = new TokenClaims(1L, EMAIL, Role.ADMIN.getValue(), "refresh", "old", Instant.MAX, "device", null);
        when(sessions.currentRefresh("token")).thenReturn(Optional.of(claims));
        when(sessions.findMember(claims)).thenReturn(Optional.of(Member.builder().id(1L).email(EMAIL).role(Role.USER).build()));

        ResponseEntity<?> response = auth.refresh(new MobileAuthRequest("token"), IP);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(sessions).revokeById("old");
        verifyNoInteractions(renewal);
    }

    private MobileAuthResponse expectSession() {
        Member updated = Member.builder().id(1L).email(EMAIL).build();
        AuthenticationTokens tokens = new AuthenticationTokens("access", "refresh",
                Instant.ofEpochSecond(900), Instant.ofEpochSecond(3600));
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

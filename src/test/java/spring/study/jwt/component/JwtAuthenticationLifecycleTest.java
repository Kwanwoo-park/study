package spring.study.jwt.component;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;
import spring.study.admin.config.AdminSessionCheck;
import spring.study.admin.controller.AdminFileController;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class JwtAuthenticationLifecycleTest {
    private final JwtTokenProvider provider = spy(JwtFilterFixture.tokens());
    private final MemberService memberService = mock(MemberService.class);
    private final JwtCookieService cookies = new JwtCookieService();
    private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
    private final MemberTokenCacheService cache = mock(MemberTokenCacheService.class);
    private final RefreshTokenRotation rotation = mock(RefreshTokenRotation.class);
    private final Member member = Member.builder().id(9L).email("member@example.test").role(Role.USER).build();
    private final JwtAuthenticationFilter filter = JwtFilterFixture.create(provider, memberService, cookies,
            refreshTokens, cache, mock(OnlineUserService.class), rotation);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/board/main");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void validAccessCookieDoesNotIssueOrRotateAnyToken() throws Exception {
        when(refreshTokens.isSessionValid("browser", member.getId())).thenReturn(true);
        String access = provider.createAccessToken(member, "browser").value();
        clearInvocations(provider);
        when(cache.findOrLoad(eq(member.getId()), any(Duration.class))).thenReturn(Optional.of(member));
        request.setCookies(new Cookie(JwtCookieService.ACCESS_COOKIE, access));

        filter.doFilter(request, response, mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isSameAs(member);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
        verify(provider, never()).createAccessToken(any(), any(), any());
        verify(provider, never()).createRefreshToken(any(), any(), any());
        verify(refreshTokens).isSessionValid("browser", member.getId());
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 14})
    void expiredAccessRotatesRefreshOnlyInLastDay(long remainingDays) throws Exception {
        Member updated = Member.builder().id(member.getId()).email(member.getEmail())
                .role(member.getRole()).lastLoginTime(LocalDateTime.now()).build();
        when(memberService.updateLastLoginTime(member.getId())).thenReturn(updated);
        ReflectionTestUtils.setField(provider, "accessTokenMinutes", -1L);
        String expiredAccess = provider.createAccessToken(member, "browser").value();
        ReflectionTestUtils.setField(provider, "accessTokenMinutes", 15L);
        ReflectionTestUtils.setField(provider, "refreshTokenDays", remainingDays);
        IssuedToken refresh = provider.createRefreshToken(member, "browser");
        ReflectionTestUtils.setField(provider, "refreshTokenDays", 14L);
        clearInvocations(provider);
        when(refreshTokens.isValid(refresh.jti(), member.getId())).thenReturn(true);
        when(cache.findOrLoad(eq(member.getId()), any(Duration.class))).thenReturn(Optional.of(member));

        request.setCookies(new Cookie(JwtCookieService.ACCESS_COOKIE, expiredAccess),
                new Cookie(JwtCookieService.REFRESH_COOKIE, refresh.value()));
        if (remainingDays == 1) {
            when(rotation.rotate(eq(refresh.jti()), anyString(), eq(member), any(Duration.class), any())).thenReturn(true);
        }

        filter.doFilter(request, response, mock(FilterChain.class));

        verify(provider).createAccessToken(member, "browser", null);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isSameAs(member);
        if (remainingDays == 1) {
            assertThat(response.getHeaders("Set-Cookie")).hasSize(2);
            assertThat(cookies.currentRefreshToken(request)).isEqualTo(response.getCookie(JwtCookieService.REFRESH_COOKIE).getValue());
            assertThat(cookies.currentRefreshToken(request)).isNotEqualTo(refresh.value());
            verify(provider).createRefreshToken(member, "browser", null);
        } else {
            assertThat(response.getHeaders("Set-Cookie")).hasSize(1);
            assertThat(response.getCookie(JwtCookieService.REFRESH_COOKIE)).isNull();
            assertThat(cookies.currentRefreshToken(request)).isEqualTo(refresh.value());
            verify(cache).save(same(updated), any(Duration.class));
            verify(provider, never()).createRefreshToken(any(), any(), any());
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {60, 600, 1900})
    void renewalDoesNotExtendTheAdminDownloadWindow(long secondsAgo) throws Exception {
        Member admin = Member.builder().id(17L).email("admin@example.test").role(Role.ADMIN)
                .lastLoginTime(LocalDateTime.now()).build();
        Instant then = Instant.now().minusSeconds(secondsAgo).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        IssuedToken refresh = provider.createRefreshToken(admin, "browser", then);
        when(refreshTokens.isValid(refresh.jti(), admin.getId())).thenReturn(true);
        when(cache.findOrLoad(eq(admin.getId()), any(Duration.class))).thenReturn(Optional.of(admin));
        request.setRequestURI("/api/admin/files/fixture/download");
        request.setCookies(new Cookie(JwtCookieService.REFRESH_COOKIE, refresh.value()));
        HandlerMethod method = new HandlerMethod(mock(AdminFileController.class),
                AdminFileController.class.getMethod("download", String.class));
        filter.doFilter(request, response, (req, res) ->
                assertThat(new AdminSessionCheck().preHandle(request, response, method)).isEqualTo(secondsAgo < 600));
        String token = response.getCookie(JwtCookieService.ACCESS_COOKIE).getValue();
        assertThat(provider.parse(token, "access").adminVerifiedAt()).isEqualTo(then);
        assertThat(response.getStatus()).isEqualTo(secondsAgo < 600 ? 200 : 403);
        if (secondsAgo >= 600) assertThat(response.getContentAsString()).contains("ADMIN_RELOGIN_REQUIRED");
    }

    @Test
    void concurrentRotationKeepsWinningCookies() throws Exception {
        ReflectionTestUtils.setField(provider, "refreshTokenDays", 1L);
        IssuedToken refresh = provider.createRefreshToken(member, "browser");
        when(refreshTokens.isValid(refresh.jti(), member.getId())).thenReturn(true);
        when(cache.findOrLoad(eq(member.getId()), any(Duration.class))).thenReturn(Optional.of(member));
        request.setCookies(new Cookie(JwtCookieService.REFRESH_COOKIE, refresh.value()));

        filter.doFilter(request, response, mock(FilterChain.class));

        verify(rotation).rotate(eq(refresh.jti()), anyString(), eq(member), any(Duration.class), any());
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void revokedRefreshCookieCannotAuthenticateEvenOnLogout() throws Exception {
        IssuedToken refresh = provider.createRefreshToken(member, "browser");
        clearInvocations(provider);
        request.setRequestURI("/api/member/logout");
        request.setCookies(new Cookie(JwtCookieService.REFRESH_COOKIE, refresh.value()));

        filter.doFilter(request, response, mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
        verify(refreshTokens).rejectReuse(argThat(claims -> claims.jti().equals(refresh.jti())));
        verifyNoInteractions(cache);
        verify(provider, never()).createRefreshToken(any(), any(), any());
    }
}

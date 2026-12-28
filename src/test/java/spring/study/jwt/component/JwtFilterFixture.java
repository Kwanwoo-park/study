package spring.study.jwt.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.service.MemberService;

import static org.mockito.Mockito.mock;

public final class JwtFilterFixture {
    private JwtFilterFixture() {}

    public static JwtTokenProvider tokens() {
        JwtTokenProvider provider = new JwtTokenProvider(new ObjectMapper());
        ReflectionTestUtils.setField(provider, "configuredSecret", "test-secret-that-is-at-least-thirty-two-bytes-long");
        ReflectionTestUtils.setField(provider, "issuer", "study-test");
        ReflectionTestUtils.setField(provider, "accessTokenMinutes", 15L);
        ReflectionTestUtils.setField(provider, "refreshTokenDays", 14L);
        provider.initializeSecret();
        return provider;
    }

    public static JwtAuthenticationFilter anonymous(JwtCookieService cookies) {
        return create(mock(JwtTokenProvider.class), mock(MemberService.class), cookies,
                mock(RefreshTokenService.class), mock(MemberTokenCacheService.class),
                mock(OnlineUserService.class), mock(RefreshTokenRotation.class));
    }

    public static String verifiedAdminAccess(JwtTokenProvider provider, spring.study.member.entity.Member admin) {
        return provider.createAccessToken(admin, "test-session", java.time.Instant.now()).value();
    }

    public static JwtAuthenticationFilter bearer(JwtTokenProvider provider, MemberTokenCacheService cache) {
        RefreshTokenService tokens = mock(RefreshTokenService.class);
        org.mockito.Mockito.when(tokens.isSessionValid(org.mockito.ArgumentMatchers.eq("test-session"),
                org.mockito.ArgumentMatchers.anyLong())).thenReturn(true);
        return create(provider, mock(MemberService.class), new JwtCookieService(),
                tokens, cache, mock(OnlineUserService.class), mock(RefreshTokenRotation.class));
    }

    public static JwtAuthenticationFilter create(
            JwtTokenProvider provider, MemberService members, JwtCookieService cookies, RefreshTokenService tokens,
            MemberTokenCacheService cache, OnlineUserService online, RefreshTokenRotation rotation) {
        return new JwtAuthenticationFilter(provider, cookies, tokens, online,
                new LoginSessions(provider, cache, tokens, cookies),
                new SessionRenewal(provider, members, tokens, cache, rotation));
    }
}

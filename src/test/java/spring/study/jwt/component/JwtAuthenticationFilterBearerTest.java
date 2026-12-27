package spring.study.jwt.component;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterBearerTest {
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bearerAccessTokenAuthenticatesWithoutCookies() throws Exception {
        var provider = JwtFilterFixture.tokens();
        var member = Member.builder().id(9L).email("mobile@test.com").role(Role.USER).build();
        var cookieService = mock(JwtCookieService.class);
        var tokenCache = mock(MemberTokenCacheService.class);
        var onlineUserService = mock(OnlineUserService.class);
        var sessions = mock(RefreshTokenService.class);
        when(sessions.isSessionValid("device", 9L)).thenReturn(true);
        when(tokenCache.findOrLoad(eq(9L), any(Duration.class))).thenReturn(Optional.of(member));
        var filter = JwtFilterFixture.create(provider, mock(MemberService.class), cookieService,
                sessions, tokenCache, onlineUserService, mock(RefreshTokenRotation.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + provider.createAccessToken(member, "device").value());
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertTrue(JwtAuthenticationFilter.verifiedBearer(request));
        assertEquals(member.getEmail(), SecurityContextHolder.getContext().getAuthentication().getName());
        verifyNoInteractions(cookieService);
        verify(onlineUserService).markMobileActive(9L);
        verify(chain).doFilter(any(), any());
    }
}

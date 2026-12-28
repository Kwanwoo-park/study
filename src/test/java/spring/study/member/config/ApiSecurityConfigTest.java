package spring.study.member.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import spring.study.board.config.BoardPaymentSecurity;
import spring.study.common.component.RateLimitTestConfig;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ApiSecurityConfigTest.Config.class)
@WebAppConfiguration
class ApiSecurityConfigTest {
    @Autowired FilterChainProxy security;

    @Test
    void publicRoutesAreLimitedToTheirHttpMethods() throws Exception {
        for (String path : new String[]{"/api/member/csrf", "/api/member/find/info",
                "/api/mobile/capabilities", "/api/mobile/auth/oauth/google", "/api/mobile/auth/oauth/naver"}) {
            assertThat(send("GET", path).getStatus()).as(path).isEqualTo(204);
            assertThat(send("POST", path).getStatus()).as(path).isEqualTo(401);
        }
        for (String path : new String[]{"/api/member/register", "/api/member/logout", "/api/mail/confirm",
                "/api/mail/verify", "/api/appeal", "/api/appeal/verification/send", "/api/appeal/verification/verify",
                "/api/mobile/auth/login", "/api/mobile/auth/refresh", "/api/mobile/auth/logout",
                "/api/mobile/auth/admin-login", "/api/mobile/auth/oauth/exchange"}) {
            assertThat(send("POST", path).getStatus()).as(path).isEqualTo(204);
            assertThat(send("GET", path).getStatus()).as(path).isEqualTo(401);
        }
        assertThat(send("PATCH", "/api/member/updatePassword").getStatus()).isEqualTo(204);
        assertThat(send("PATCH", "/api/member/updatePassword/authenticated").getStatus()).isEqualTo(401);
    }

    @Test
    void newApisFailClosedAndAdminApisRequireTheAdminRole() throws Exception {
        for (String path : new String[]{"/api/new-feature", "/api/member/search", "/api/mobile/auth/me",
                "/api/appeal/context", "/api/member/duplicateCheck", "/api/admin/member/online"}) {
            MockHttpServletResponse denied = send("GET", path);
            assertThat(denied.getStatus()).as(path).isEqualTo(401);
            assertThat(denied.getContentAsString()).contains("\"result\":-10");
            assertThat(denied.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(denied.getRedirectedUrl()).isNull();
        }
        assertThat(send("PATCH", "/api/member/updatePhone").getStatus()).isEqualTo(401);
        assertThat(bearer("GET", "/api/member/search", "user").getStatus()).isEqualTo(204);
        assertThat(bearer("GET", "/api/admin/member/online", "user").getStatus()).isEqualTo(403);
        assertThat(bearer("GET", "/api/admin/member/online", "admin").getStatus()).isEqualTo(204);
    }

    @Test
    void browserWritesKeepCsrfAndOnlyVerifiedBearerRequestsCanSkipIt() throws Exception {
        MockHttpServletResponse csrf = send("GET", "/api/member/csrf");
        Cookie cookie = csrf.getCookie("__Host-STUDY-CSRF");
        MockHttpServletRequest login = new MockHttpServletRequest("PATCH", "/api/member/login");
        assertThat(send("PATCH", "/api/member/login").getStatus()).isEqualTo(403);
        assertThat(send("POST", "/api/member/admin-login").getStatus()).isEqualTo(403);
        login.setCookies(cookie);
        login.addHeader("X-Study-CSRF", csrf.getContentAsString());
        assertThat(send(login).getStatus()).isEqualTo(204);
        MockHttpServletRequest write = new MockHttpServletRequest("PATCH", "/api/member/visibility");
        Cookie access = new Cookie(JwtCookieService.ACCESS_COOKIE, "user");
        write.setCookies(access);
        assertThat(send(write).getStatus()).isEqualTo(403);
        MockHttpServletRequest authorized = new MockHttpServletRequest("PATCH", "/api/member/visibility");
        authorized.setCookies(access, cookie);
        authorized.addHeader("X-Study-CSRF", csrf.getContentAsString());
        assertThat(send(authorized).getStatus()).isEqualTo(204);
        assertThat(bearer("PATCH", "/api/member/visibility", "user").getStatus()).isEqualTo(204);
        // The dedicated payment chain must still require its own token.
        assertThat(bearer("POST", "/api/board/purchase", "user").getStatus()).isEqualTo(403);
    }

    private MockHttpServletResponse bearer(String method, String path, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("Authorization", "Bearer " + token);
        return send(request);
    }

    private MockHttpServletResponse send(String method, String path) throws Exception {
        return send(new MockHttpServletRequest(method, path));
    }

    private MockHttpServletResponse send(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        security.doFilter(request, response, (req, res) -> {
            if (request.getRequestURI().equals("/api/member/csrf")) {
                res.getWriter().write(((CsrfToken) req.getAttribute(CsrfToken.class.getName())).getToken());
            }
            ((HttpServletResponse) res).setStatus(204);
        });
        return response;
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({RateLimitTestConfig.class, ApiSecurityConfig.class, BoardPaymentSecurity.class})
    static class Config {
        @Bean JwtAuthenticationFilter jwt() {
            JwtTokenProvider provider = mock(JwtTokenProvider.class);
            MemberTokenCacheService cache = mock(MemberTokenCacheService.class);
            for (Role role : new Role[]{Role.USER, Role.ADMIN}) {
                String token = role == Role.USER ? "user" : "admin";
                Member member = Member.builder().id(role == Role.USER ? 1L : 2L).email(token + "@example.test").role(role).build();
                when(provider.parse(token, "access")).thenReturn(new TokenClaims(member.getId(), member.getEmail(),
                        role.getValue(), "access", "test", Instant.now().plusSeconds(600), "test-session", Instant.now()));
                when(cache.findOrLoad(eq(member.getId()), any())).thenReturn(Optional.of(member));
            }
            return JwtFilterFixture.bearer(provider, cache);
        }
    }
}

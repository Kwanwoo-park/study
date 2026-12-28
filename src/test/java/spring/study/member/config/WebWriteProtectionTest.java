package spring.study.member.config;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import spring.study.jwt.service.JwtCookieService;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class WebWriteProtectionTest {
    @Test
    void validatesCookieAndMaskedHeaderTogetherAndNeverTrustsAnUnverifiedBearer() throws Exception {
        CsrfFilter filter = new CsrfFilter(WebWriteProtection.repository(true));
        filter.setRequireCsrfProtectionMatcher(WebWriteProtection::required);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> token = new AtomicReference<>();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/member/csrf"), response,
                (req, res) -> token.set(((CsrfToken) req.getAttribute(CsrfToken.class.getName())).getToken()));
        Cookie cookie = response.getCookie("__Host-STUDY-CSRF");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();

        for (String path : new String[]{"/api/account/tran", "/api/member/logout", "/api/admin/member/deny",
                "/api/admin/recovery-codes", "/api/member/admin-login"}) {
            for (String value : new String[]{null, "unrelated", token.get()}) {
                MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
                request.setCookies(cookie, new Cookie(JwtCookieService.REFRESH_COOKIE, "cookie"));
                request.addHeader("Authorization", "Bearer unverified");
                if (value != null) request.addHeader("X-Study-CSRF", value);
                MockFilterChain chain = new MockFilterChain();
                MockHttpServletResponse result = new MockHttpServletResponse();
                filter.doFilter(request, result, chain);
                boolean valid = token.get().equals(value);
                assertThat(result.getStatus()).isEqualTo(valid ? 200 : 403);
                assertThat(chain.getRequest() != null).isEqualTo(valid);
            }
        }
        assertThat(WebWriteProtection.required(new MockHttpServletRequest("PATCH", "/api/member/login"))).isTrue();
        assertThat(WebWriteProtection.required(new MockHttpServletRequest("POST", "/api/mobile/auth/login"))).isFalse();
    }
}

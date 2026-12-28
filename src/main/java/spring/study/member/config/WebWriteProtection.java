package spring.study.member.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.service.JwtCookieService;

final class WebWriteProtection {
    private WebWriteProtection() {}

    static void configure(CsrfConfigurer<HttpSecurity> csrf, boolean secure) {
        csrf.csrfTokenRepository(repository(secure))
                .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                .requireCsrfProtectionMatcher(WebWriteProtection::required);
    }

    static CookieCsrfTokenRepository repository(boolean secure) {
        CookieCsrfTokenRepository tokens = new CookieCsrfTokenRepository();
        tokens.setCookieName(secure ? "__Host-STUDY-CSRF" : "STUDY-CSRF");
        tokens.setHeaderName("X-Study-CSRF");
        tokens.setCookieCustomizer(c -> c.path("/").httpOnly(true).secure(secure).sameSite("Lax"));
        return tokens;
    }

    static boolean required(HttpServletRequest request) {
        if (!CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)) return false;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/api/member/login") || path.equals("/api/member/admin-login")) return true;
        if (JwtAuthenticationFilter.verifiedBearer(request)) return false;
        if (!path.startsWith("/api/") && !path.startsWith("/admin/")) return false;
        if (request.getCookies() == null) return false;
        for (Cookie cookie : request.getCookies()) {
            if (JwtCookieService.ACCESS_COOKIE.equals(cookie.getName()) ||
                    JwtCookieService.REFRESH_COOKIE.equals(cookie.getName())) return true;
        }
        return false;
    }
}

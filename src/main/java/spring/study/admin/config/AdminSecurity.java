package spring.study.admin.config;

import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.common.config.MemberRequestFilters;

final class AdminSecurity {
    private AdminSecurity() {}

    static HttpSecurity forPaths(HttpSecurity http, MemberRequestFilters filters, String... paths) throws Exception {
        return filters.apply(http)
                .securityMatcher(paths)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("ADMIN"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(RequestCacheConfigurer::disable);
    }

    static CookieCsrfTokenRepository csrfCookie(String name, String path) {
        CookieCsrfTokenRepository csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName(name);
        csrf.setCookiePath(path);
        return csrf;
    }

    static SecurityFilterChain form(HttpSecurity http, MemberRequestFilters filters, String path, String cookie)
            throws Exception {
        return forPaths(http, filters, path, path + "/**")
                .csrf(config -> config.csrfTokenRepository(csrfCookie(cookie, path)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .build();
    }
}

package spring.study.studio;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class StudioSecurity {
    @Bean @Order(11)
    SecurityFilterChain studioChain(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName("STUDIO-CSRF");
        csrf.setCookiePath("/api/studio");
        return filters.apply(http)
                .securityMatcher("/studio", "/api/studio/**")
                .csrf(c -> c.csrfTokenRepository(csrf).sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        .ignoringRequestMatchers(req -> "native".equals(req.getHeader("X-Study-Client"))
                                && req.getHeader("Authorization") != null && req.getHeader("Authorization").startsWith("Bearer ")))
                .authorizeHttpRequests(a -> a.requestMatchers("/api/studio/admin/**").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                .exceptionHandling(c -> c.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).build();
    }
}

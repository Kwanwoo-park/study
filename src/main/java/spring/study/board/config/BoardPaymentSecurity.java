package spring.study.board.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class BoardPaymentSecurity {
    @Bean
    @Order(12)
    SecurityFilterChain paymentChain(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return protect(http, filters, "/api/board/purchase", "/api/board/purchase", "BOARD-PAYMENT-CSRF");
    }

    @Bean
    @Order(13)
    SecurityFilterChain memberPaymentChain(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return protect(http, filters, "/api/payments/**", "/api/payments", "MEMBER-PAYMENT-CSRF");
    }

    private SecurityFilterChain protect(HttpSecurity http, MemberRequestFilters filters, String pattern,
                                        String path, String cookie) throws Exception {
        CookieCsrfTokenRepository csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName(cookie);
        csrf.setCookiePath(path);
        return filters.apply(http).securityMatcher(pattern)
                .csrf(c -> c.csrfTokenRepository(csrf).sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .authorizeHttpRequests(a -> a.anyRequest().hasAnyRole("USER", "ADMIN"))
                .exceptionHandling(c -> c.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).build();
    }
}

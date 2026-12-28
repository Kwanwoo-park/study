package spring.study.recommendation.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class RecommendationSecurityConfig {
    @Bean
    @Order(8)
    public SecurityFilterChain recommendationSecurity(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return protect(filters.apply(http), "ADMIN-VIDEO-CSRF", "/admin/recommendation")
                .securityMatcher("/admin/recommendation", "/admin/recommendation/**")
                .authorizeHttpRequests(access -> access.anyRequest().hasRole("ADMIN"))
                .build();
    }

    @Bean
    @Order(9)
    public SecurityFilterChain videoViews(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return protect(filters.apply(http), "VIDEO-VIEW-CSRF", "/recommendation")
                .securityMatcher("/recommendation", "/recommendation/*/view", "/recommendation/*/save")
                .authorizeHttpRequests(access -> access
                        .requestMatchers(HttpMethod.GET, "/recommendation").permitAll()
                        .anyRequest().hasAnyRole("USER", "ADMIN"))
                .build();
    }

    private HttpSecurity protect(HttpSecurity http, String name, String path) throws Exception {
        CookieCsrfTokenRepository csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName(name);
        csrf.setCookiePath(path);
        return http.csrf(config -> config.csrfTokenRepository(csrf)
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(RequestCacheConfigurer::disable);
    }
}

package spring.study.recommendation.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class RecommendationSecurityConfig {
    @Bean
    @Order(8)
    public SecurityFilterChain recommendationSecurity(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName("ADMIN-VIDEO-CSRF");
        csrf.setCookiePath("/admin/recommendation");

        return filters.apply(http).securityMatcher("/admin/recommendation", "/admin/recommendation/**")
                .authorizeHttpRequests(access -> access.anyRequest().hasRole("ADMIN"))
                .csrf(config -> config.csrfTokenRepository(csrf))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(RequestCacheConfigurer::disable)
                .build();
    }
}

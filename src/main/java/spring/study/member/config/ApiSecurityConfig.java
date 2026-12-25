package spring.study.member.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import spring.study.common.config.MemberRequestFilters;

import java.io.IOException;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
public class ApiSecurityConfig {
    // Specialised chains (payments, memos, studio and admin tools) keep their own CSRF and role checks.
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE - 1)
    SecurityFilterChain apiFilterChain(HttpSecurity http, MemberRequestFilters filters,
                                       @Value("${security.jwt.secure-cookie:true}") boolean secure) throws Exception {
        return filters.apply(http).securityMatcher("/api/**")
                .csrf(csrf -> WebWriteProtection.configure(csrf, secure))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/member/csrf", "/api/member/find/info",
                                "/api/mobile/capabilities", "/api/mobile/auth/oauth/google",
                                "/api/mobile/auth/oauth/naver").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/member/login", "/api/member/updatePassword").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/member/register", "/api/member/admin-login",
                                "/api/member/logout", "/api/mail/confirm", "/api/mail/verify",
                                "/api/appeal", "/api/appeal/verification/send", "/api/appeal/verification/verify",
                                "/api/mobile/auth/login", "/api/mobile/auth/admin-login", "/api/mobile/auth/refresh",
                                "/api/mobile/auth/logout", "/api/mobile/auth/oauth/exchange").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> deny(response, 401))
                        .accessDeniedHandler((request, response, error) -> deny(response, 403)))
                .requestCache(RequestCacheConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.requireExplicitSave(false))
                .build();
    }

    private static void deny(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(status == 401
                ? "{\"result\":-10,\"message\":\"유효하지 않은 세션\"}"
                : "{\"result\":-1,\"message\":\"허용되지 않은 요청입니다.\"}");
    }
}

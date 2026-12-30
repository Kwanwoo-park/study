package spring.study.admin.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class KafkaOperationsSecurityConfig {
    private static void customize(ExceptionHandlingConfigurer<HttpSecurity> errors) {
        errors
                .authenticationEntryPoint((request, response, error) -> response.sendError(request.getRequestURI().contains("/api/") ? 401 : 404))
                .accessDeniedHandler((request, response, error) -> response.sendError(request.getRequestURI().contains("/api/") ? 403 : 404));
    }

    @Bean("kafkaOperationsFilterChain")
    @Order(4)
    public SecurityFilterChain kafkaOpsFilterChain(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return AdminSecurity.forPaths(http, filters,
                "/admin/kafka", "/admin/kafka/**",
                "/api/admin/kafka", "/api/admin/kafka/**")
                .csrf(config -> config.csrfTokenRepository(AdminSecurity.csrfCookie("KAFKA-ADMIN-CSRF", "/api/admin/kafka")))
                .exceptionHandling(KafkaOperationsSecurityConfig::customize)
                .build();
    }
}

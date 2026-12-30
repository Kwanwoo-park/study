package spring.study.admin.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class AdminFileSecurityConfig {
    @Bean
    @Order(1)
    public SecurityFilterChain adminFileFilterChain(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return AdminSecurity.forPaths(http, filters,
                "/admin/files", "/api/admin/files", "/api/admin/files/**")
                .csrf(config -> config.csrfTokenRepository(AdminSecurity.csrfCookie("ADMIN-FILES-CSRF", "/api/admin/files")))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, error) -> response.setStatus(403)))
                .build();
    }
}

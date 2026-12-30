package spring.study.admin.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import spring.study.common.config.MemberRequestFilters;

@Configuration
@ConditionalOnWebApplication
public class IpBlockSecurityConfig {
    @Bean
    @Order(6)
    public SecurityFilterChain ipBlockSecurity(HttpSecurity http, MemberRequestFilters filters) throws Exception {
        return AdminSecurity.form(http, filters, "/admin/ip-blocks", "ADMIN-IP-BLOCK-CSRF");
    }
}

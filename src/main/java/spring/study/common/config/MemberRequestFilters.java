package spring.study.common.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import spring.study.common.component.RequestRateLimitFilter;
import spring.study.jwt.component.JwtAuthenticationFilter;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
@RequiredArgsConstructor
public class MemberRequestFilters implements WebMvcConfigurer {
    private final JwtAuthenticationFilter jwt;
    private final RequestRateLimitFilter rate;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rate);
    }

    public HttpSecurity apply(HttpSecurity http) {
        // Restore the verified identity before counting, including requests rejected by CSRF or authorization.
        return http.addFilterAfter(jwt, HeaderWriterFilter.class).addFilterAfter(rate, JwtAuthenticationFilter.class);
    }

    @Bean
    static FilterRegistrationBean<RequestRateLimitFilter> rateFilterRegistration(RequestRateLimitFilter filter) {
        FilterRegistrationBean<RequestRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}

package spring.study.admin.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Role;

import java.io.IOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Instant;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
@Slf4j
public class AdminSessionCheck implements WebMvcConfigurer, HandlerInterceptor {
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Required {}

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Required.class)) return true;
        // The signed login proof is valid for the entire session, including token renewals.
        boolean verified = JwtAuthenticationFilter.verifiedRole(request) == Role.ADMIN
                && request.getAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT) instanceof Instant;
        log.info("Admin session action={} verified={}", method.getMethod().getName(), verified);
        if (verified) return true;

        response.setHeader("Cache-Control", "no-store");
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("""
                {"result":-1,"message":"관리자 로그인이 필요합니다."}
                """);
        return false;
    }
}

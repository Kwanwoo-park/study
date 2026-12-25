package spring.study.admin.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
    private static final String RELOGIN_MESSAGE =
            "이 작업은 관리자 로그인 후 10분 이내에만 가능합니다. 로그아웃 후 다시 로그인해 주세요.";
    private static final String RELOGIN_JSON = """
            {"result":-1,"code":"ADMIN_RELOGIN_REQUIRED","message":"%s"}
            """.formatted(RELOGIN_MESSAGE);

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Required {
        boolean recent() default false;
    }

    public static boolean recent(HttpServletRequest request) {
        Instant now = Instant.now();
        return request.getAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT) instanceof Instant verified
                && verified.isAfter(now.minusSeconds(600)) && !verified.isAfter(now.plusSeconds(5));
    }

    public static ResponseEntity<String> reloginRequired() {
        return ResponseEntity.status(403).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON).body(RELOGIN_JSON);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Required.class)) return true;
        // Renewal preserves the original login time, including for actions requiring a recent login.
        boolean verified = JwtAuthenticationFilter.verifiedRole(request) == Role.ADMIN
                && request.getAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT) instanceof Instant;
        boolean allowed = verified && (!method.getMethodAnnotation(Required.class).recent() || recent(request));
        log.info("Admin session action={} allowed={}", method.getMethod().getName(), allowed);
        if (allowed) return true;

        response.setHeader("Cache-Control", "no-store");
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        if (verified && "navigate".equals(request.getHeader("Sec-Fetch-Mode"))) {
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write(RELOGIN_MESSAGE);
            return false;
        }
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(verified ? RELOGIN_JSON : """
                {"result":-1,"message":"관리자 로그인이 필요합니다."}
                """);
        return false;
    }
}

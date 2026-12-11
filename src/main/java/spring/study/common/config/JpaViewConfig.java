package spring.study.common.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "spring.jpa.open-in-view", matchIfMissing = true)
@RequiredArgsConstructor
public class JpaViewConfig implements WebMvcConfigurer {
    private final OpenEntityManagerInViewInterceptor interceptor;

    @Bean
    static OpenEntityManagerInViewInterceptor viewEntityManager() {
        return new OpenEntityManagerInViewInterceptor();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // A stream can stay open for an hour. Each IP check should release its database connection.
        registry.addWebRequestInterceptor(interceptor).excludePathPatterns("/api/notification/stream");
    }
}

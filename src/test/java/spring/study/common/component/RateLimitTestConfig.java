package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import spring.study.common.config.MemberRequestFilters;

import java.io.IOException;
import java.util.List;

import static org.mockito.Mockito.mock;

@TestConfiguration(proxyBeanMethods = false)
@Import(MemberRequestFilters.class)
public class RateLimitTestConfig {
    @Bean RequestRateLimiter requestRateLimiter() { return mock(RequestRateLimiter.class); }

    @Bean RequestRateLimitFilter requestRateFilter(RequestRateLimiter limiter) throws IOException {
        return new RequestRateLimitFilter(new IpBlockClientAddress(List.of()), limiter, new ObjectMapper(), new Resource[0]);
    }
}

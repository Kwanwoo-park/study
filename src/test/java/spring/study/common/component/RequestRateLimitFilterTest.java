package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RequestRateLimitFilterTest {
    private final IpRequestRateLimiter limiter = mock(IpRequestRateLimiter.class);
    private final RequestRateLimitFilter filter;

    RequestRateLimitFilterTest() throws IOException {
        filter = new RequestRateLimitFilter(new IpBlockClientAddress(List.of("192.0.2.1")), limiter, new ObjectMapper(),
                new Resource[]{new ClassPathResource("static/js/common/common.js")});
    }

    @Test
    void usesTheTrustedClientAddressAcrossRoutesAndRejectsBeforeTheHandler() throws Exception {
        String client = "203.0.113.6";
        when(limiter.tryAcquire(client)).thenReturn(true, false);
        var first = request("POST", "/api/mobile/auth/login", "192.0.2.1");
        first.addHeader("X-Forwarded-For", client);
        var chain = new MockFilterChain();
        filter.doFilter(first, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(first);

        var next = request("GET", "/board/main", client);
        next.addHeader("X-Forwarded-For", "203.0.113.7");
        var rejected = new MockFilterChain();
        var response = new MockHttpServletResponse();
        filter.doFilter(next, response, rejected);
        assertThat(rejected.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).get("result").asInt()).isEqualTo(-429);
        assertThat(RequestRateLimitFilter.isRateLimitResponse(next, 429)).isTrue();
        verify(limiter, times(2)).tryAcquire(client);
    }

    @Test
    void skipsOnlyAssetReadsAndInternalDispatches() throws Exception {
        String client = "203.0.113.7";
        for (String method : List.of("GET", "HEAD")) {
            var asset = request(method, "/js/common/common.js", client);
            asset.setQueryString("v=2");
            var chain = new MockFilterChain();
            filter.doFilter(asset, new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isSameAs(asset);
        }
        for (var dispatch : List.of(DispatcherType.FORWARD, DispatcherType.ASYNC, DispatcherType.ERROR)) {
            var internal = request("GET", "/api/notification/stream", client);
            internal.setDispatcherType(dispatch);
            filter.doFilter(internal, new MockHttpServletResponse(), new MockFilterChain());
        }
        verifyNoInteractions(limiter);

        filter.doFilter(request("POST", "/js/common/common.js", client), new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("GET", "/js/missing.js", client), new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("GET", "/ws/chat/info", client), new MockHttpServletResponse(), new MockFilterChain());
        verify(limiter, times(3)).tryAcquire(client);
    }

    @Test
    void returnsServiceUnavailableWhenTheSharedCounterIsUnavailable() throws Exception {
        var request = request("GET", "/api/board/load", "203.0.113.8");
        when(limiter.tryAcquire("203.0.113.8")).thenThrow(new RedisConnectionFailureException("unavailable"));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(RequestRateLimitFilter.isRateLimitResponse(request, 429)).isFalse();
    }

    private MockHttpServletRequest request(String method, String path, String ip) {
        var request = new MockHttpServletRequest(method, "/study" + path);
        request.setContextPath("/study");
        request.setRemoteAddr(ip);
        return request;
    }
}

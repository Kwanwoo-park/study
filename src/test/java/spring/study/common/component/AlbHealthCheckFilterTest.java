package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServlet;
import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import spring.study.admin.service.IpBlockService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AlbHealthCheckFilterTest {
    private static final String PATH = "/internal/health/alb";
    private static final List<String> SUBNETS = List.of("192.0.2.0/27", "192.0.2.64/27");
    private final ApplicationAvailability availability = mock(ApplicationAvailability.class);
    private final AlbHealthCheckFilter health = new AlbHealthCheckFilter(SUBNETS, availability);

    @Test
    void respondsOnlyWithReadinessAndNeverDispatchesTheProbe() throws Exception {
        when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC, ReadinessState.REFUSING_TRAFFIC);
        assertThat(status(health, probe())).isEqualTo(200);
        MockHttpServletRequest otherZone = probe();
        otherZone.setRemoteAddr("192.0.2.70");
        assertThat(status(health, otherZone)).isEqualTo(503);
    }

    @Test
    void requiresAnAllowedSocketPeerAndADirectGetWithoutForwardedHeaders() throws Exception {
        assertThat(status(new AlbHealthCheckFilter(List.of(), availability), probe())).isEqualTo(404);
        assertThatThrownBy(() -> new AlbHealthCheckFilter(List.of("0.0.0.0/0"), availability))
                .isInstanceOf(IllegalArgumentException.class);
        MockHttpServletRequest outsider = probe();
        outsider.setRemoteAddr("198.51.100.1");
        MockHttpServletRequest post = probe();
        post.setMethod("POST");
        MockHttpServletRequest query = probe();
        query.setQueryString("check=true");
        MockHttpServletRequest browser = probe();
        browser.removeHeader(HttpHeaders.USER_AGENT);
        for (MockHttpServletRequest request : List.of(outsider, post, query, browser))
            assertThat(status(health, request)).isEqualTo(404);
        for (String header : List.of("X-Forwarded-For", "X-Real-IP", "Forwarded", "CF-Connecting-IP", "X-Forwarded-Proto", "X-Forwarded-Port")) {
            MockHttpServletRequest forwarded = probe();
            forwarded.addHeader(header, "192.0.2.5");
            assertThat(status(health, forwarded)).isEqualTo(404);
        }
        verifyNoInteractions(availability);
    }

    @Test
    void healthSourcesNeverAuthorizeForwardedIpsOrExemptOtherPaths() throws Exception {
        MockHttpServletRequest login = probe();
        login.setRequestURI("/api/member/login");
        IpBlockClientAddress addresses = new IpBlockClientAddress(SUBNETS, true, "X-Forwarded-For");
        IpBlockService blocks = mock(IpBlockService.class);
        IpBlockFilter ipFilter = new IpBlockFilter(addresses, blocks, new ObjectMapper(),
                mock(BlockedIpMessage.class), mock(spring.study.admin.service.LoginMonitor.class));
        assertThat(AnnotationAwareOrderComparator.INSTANCE.compare(health, ipFilter)).isNegative();
        MockHttpServletResponse response = new MockHttpServletResponse();
        health.doFilter(login, response, new MockFilterChain(new HttpServlet() {}, ipFilter));
        assertThat(response.getStatus()).isEqualTo(400);
        verifyNoInteractions(availability, blocks);

        MockHttpServletRequest forwarded = probe();
        forwarded.setRequestURI(PATH + "/extra");
        forwarded.addHeader("X-Forwarded-For", "203.0.113.12, 198.51.100.7");
        assertThat(new IpBlockClientAddress(List.of()).resolve(forwarded)).isEqualTo("192.0.2.5");
        health.doFilter(forwarded, new MockHttpServletResponse(), new MockFilterChain(new HttpServlet() {}, ipFilter));
        verify(blocks).isBlocked("198.51.100.7");
    }

    private MockHttpServletRequest probe() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PATH);
        request.setRemoteAddr("192.0.2.5");
        request.addHeader(HttpHeaders.USER_AGENT, "ELB-HealthChecker/2.0");
        return request;
    }

    private int status(AlbHealthCheckFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response.getContentAsByteArray()).isEmpty();
        return response.getStatus();
    }
}

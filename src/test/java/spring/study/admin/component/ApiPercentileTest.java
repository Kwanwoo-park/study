package spring.study.admin.component;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import spring.study.common.trace.TraceFlow;

import static org.assertj.core.api.Assertions.assertThat;

class ApiPercentileTest {
    @Test void requestScopeLinksOnlyItsOwnOutboxAndClearsAfterTheRequest() throws Exception {
        TraceFlow traces = new TraceFlow();
        ApiMetrics metrics = new ApiMetrics(traces);
        MockHttpServletResponse response = new MockHttpServletResponse();
        metrics.doFilter(new MockHttpServletRequest("POST", "/api/message"), response, (request, result) ->
                assertThat(traces.link()).isEqualTo(response.getHeader("X-Study-Request")));
        String id = response.getHeader("X-Study-Request");
        assertThat(traces.link()).isNotEqualTo(id);
        assertThat(new TraceFlow().drain()).isEmpty();
        assertThat(traces.drain()).singleElement().satisfies(step -> {
            assertThat(step.traceId()).isEqualTo(id);
            assertThat(step.stage()).isEqualTo(TraceFlow.Stage.HTTP);
        });
        metrics.doFilter(new MockHttpServletRequest("GET", "/api/feed"), new MockHttpServletResponse(), (request, result) -> {});
        assertThat(traces.drain()).isEmpty();
    }

    @Test void latencyAndErrorsAreGroupedByRoute() {
        ApiMetrics metrics = new ApiMetrics(new TraceFlow());
        for(int i=1;i<=100;i++) metrics.record("GET /api/studio/rooms/{code}", i>95?500:200,i);
        metrics.record("GET /api/studio/month",429,9000);
        ApiMetrics.Row row = metrics.snapshot().routes().get(0);
        assertThat(row.calls()).isEqualTo(100);
        assertThat(row.averageMs()).isEqualTo(50);
        assertThat(row.p95()).isEqualTo(95);
        assertThat(row.p99()).isEqualTo(99);
        assertThat(row.failed()).isEqualTo(5);
        assertThat(metrics.lifetime().recentFailures()).isEqualTo(5);
        assertThat(metrics.lifetime().calls()).isEqualTo(101);
    }
}

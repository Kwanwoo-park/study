package spring.study.admin.component;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ApiPercentileTest {
    @Test void latencyAndErrorsAreGroupedByRoute() {
        var metrics=new ApiMetrics();
        for(int i=1;i<=100;i++) metrics.record("GET /api/studio/rooms/{code}", i>95?500:200,i);
        metrics.record("GET /api/studio/month",429,9000);
        var row=metrics.snapshot().routes().get(0);
        assertThat(row.calls()).isEqualTo(100);
        assertThat(row.averageMs()).isEqualTo(50);
        assertThat(row.p95()).isEqualTo(95);
        assertThat(row.p99()).isEqualTo(99);
        assertThat(row.failed()).isEqualTo(5);
        assertThat(metrics.lifetime().recentFailures()).isEqualTo(5);
        assertThat(metrics.lifetime().calls()).isEqualTo(101);
    }
}

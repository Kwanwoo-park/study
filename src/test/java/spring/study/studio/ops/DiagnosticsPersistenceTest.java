package spring.study.studio.ops;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import spring.study.common.trace.TraceFlow;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({TraceFlow.class, ResourceHistory.class, TraceTimeline.class})
class DiagnosticsPersistenceTest {
    @Autowired ResourceHistory history;
    @Autowired TraceTimeline traces;
    @Autowired TraceFlow flowRecorder;

    @Test void compactSeparatesDeploymentsAndExpiresOldSamples() {
        long now = System.currentTimeMillis();
        long hour = 3600000;
        long bucket = (now / hour - 26) * hour;
        sample(now - 745 * hour, "old", 100);
        sample(bucket, "a", 10);
        sample(bucket + 300000, "a", 20);
        sample(bucket + 600000, "b", 30);
        sample(now, "b", 40);
        history.compact(now);
        history.compact(now);
        assertThat(history.window(1)).extracting(ResourcePoint::getHeapBytes).containsExactly(40L);
        assertThat(history.window(7)).extracting(ResourcePoint::getHeapBytes).containsExactly(40L, 30L, 15L);
        var points = history.window(30);
        assertThat(points).hasSize(3);
        assertThat(points.get(2).samples).isEqualTo(2);
        assertThat(points.get(2).gcCount).isEqualTo(4);
    }

    private void sample(long at, String deploy, long heap) {
        var p = new ResourcePoint();
        p.sampledAt = at;
        p.deployment = deploy;
        p.heapBytes = heap;
        p.gcCount = 2;
        p.samples = 1;
        history.append(p);
    }

    @Test void timelineSeparatesNestedScopesAndOmitsExpiredSteps() {
        var id = UUID.randomUUID();
        long now = System.currentTimeMillis();
        try (var flow = flowRecorder.open(id.toString())) {
            assertThat(flowRecorder.link()).isEqualTo(id.toString());
            try (var ignored = flowRecorder.open(UUID.randomUUID().toString())) {
                flowRecorder.add(now, TraceFlow.Stage.WEBSOCKET, TraceFlow.Result.FAILED);
            }
            flowRecorder.add(now, TraceFlow.Stage.KAFKA_SEND, TraceFlow.Result.RETRY);
            flowRecorder.add(now - 90000000, TraceFlow.Stage.KAFKA_SEND, TraceFlow.Result.FAILED);
            flow.http(now - 10, false);
        }
        assertThat(flowRecorder.link()).isNotEqualTo(id.toString());
        traces.flush();
        assertThat(traces.find(id).steps()).extracting(TraceStep::getStage).containsExactly("HTTP", "KAFKA_SEND");
        traces.cleanup();
        assertThat(traces.find(id).steps()).hasSize(2);
    }
}

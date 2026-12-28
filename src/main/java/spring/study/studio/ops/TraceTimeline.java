package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.trace.TraceFlow;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
@RequiredArgsConstructor
public class TraceTimeline {
    private static final long DAY = Duration.ofDays(1).toMillis();
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final TraceFlow traces;
    private final AtomicLong unsaved = new AtomicLong();

    @Scheduled(initialDelay = 15000, fixedDelay = 15000)
    public void flush() {
        List<TraceFlow.Step> batch = traces.drain();
        if (batch.isEmpty()) return;
        try {
            jdbc.batchUpdate("insert into trace_step(trace_id, started_at, stage, result, elapsed_ms) values(?,?,?,?,?)", batch, batch.size(), (statement, step) -> {
                statement.setString(1, step.traceId());
                statement.setLong(2, step.at());
                statement.setString(3, step.stage().name());
                statement.setString(4, step.result().name());
                statement.setLong(5, step.elapsedMs());
            });
        } catch (RuntimeException error) {
            unsaved.addAndGet(batch.size());
            throw error;
        }
    }

    @Scheduled(initialDelay = 90000, fixedDelay = 300000)
    @Transactional
    public void cleanup() {
        List<Long> ids = em.createQuery("select t.id from TraceStep t where t.startedAt < :cutoff order by t.startedAt", Long.class)
                .setParameter("cutoff", System.currentTimeMillis() - DAY).setMaxResults(10000).getResultList();
        if (!ids.isEmpty()) em.createQuery("delete from TraceStep t where t.id in :ids").setParameter("ids", ids).executeUpdate();
    }

    public record Timeline(List<TraceStep> steps, long dropped, long storageErrors) {}

    @Transactional(readOnly = true)
    public Timeline find(UUID trace) {
        String filter = trace == null ? "order by t.startedAt desc, t.id desc" : "and t.traceId = :trace order by t.startedAt, t.id";
        TypedQuery<TraceStep> query = em.createQuery("from TraceStep t where t.startedAt >= :since " + filter, TraceStep.class)
                .setParameter("since", System.currentTimeMillis() - DAY);
        if (trace != null) query.setParameter("trace", trace.toString());
        return new Timeline(query.setMaxResults(trace == null ? 50 : 250).getResultList(), traces.dropped(), unsaved.get());
    }
}

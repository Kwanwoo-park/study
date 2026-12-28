package spring.study.admin.component;

import lombok.RequiredArgsConstructor;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import spring.study.common.trace.TraceFlow;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Only route templates are retained. No actual URLs, parameters or member IDs. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@RequiredArgsConstructor
public class ApiMetrics extends OncePerRequestFilter {
    private final TraceFlow traces;
    private final NavigableMap<Long, Map<String, Sample>> minutes = new TreeMap<>();
    private static final int WINDOW = 15;
    private final Sample lifetime = new Sample();
    private final ArrayDeque<Long> failures = new ArrayDeque<>();

    private static final class Sample {
        // Millisecond buckets up to one second, then progressively wider buckets.
        final TreeMap<Long,Long> times = new TreeMap<>();
        void observe(long ms) {
            long step = ms < 1000 ? 1 : ms < 10000 ? 10 : 100;
            times.merge(Math.min(300000, ms / step * step),1L,Long::sum);
        }
        long percentile(int percent) {
            long rank = (calls * percent + 99) / 100;
            for (Map.Entry<Long, Long> entry : times.entrySet()) {
                rank -= entry.getValue();
                if (rank <= 0) return entry.getKey();
            }
            return 0;
        }

        long calls, millis, limited, failed;
        void add(long count, long elapsed, long rejected, long errors) {
            calls += count;
            millis += elapsed;
            limited += rejected;
            failed += errors;
        }
    }
    public record Row(String route, long calls, long averageMs, long limited, long failed, long p95, long p99) {}
    public record Minute(long start, long calls, long limited) {}
    public record Summary(List<Row> routes, List<Minute> trend) {}

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
        String id = UUID.randomUUID().toString();
        response.setHeader("X-Study-Request", id);
        long at = System.currentTimeMillis();
        long start = System.nanoTime();
        boolean failed = true;
        TraceFlow.Scope scope = traces.open(id);
        try (scope) {
            chain.doFilter(request, response);
            failed = false;
        } finally {
            int status = failed ? 500 : response.getStatus();
            scope.http(at, status >= 400);
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String route = pattern == null ? "매핑 전 요청" : request.getMethod() + " " + pattern;
            if (status >= 400) {
                org.slf4j.LoggerFactory.getLogger(ApiMetrics.class).info("API {} {} {}", id, status, route);
            }
            record(route, status, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    synchronized void record(String route, int status, long elapsed) {
        long now = Instant.now().getEpochSecond() / 60;
        minutes.headMap(now - WINDOW + 1).clear();
        Map<String, Sample> routes = minutes.computeIfAbsent(now, minute -> new HashMap<>());
        Sample sample = routes.computeIfAbsent(route, key -> new Sample());
        sample.add(1, elapsed, status == 429 ? 1 : 0, status >= 500 ? 1 : 0);
        sample.observe(elapsed);
        lifetime.add(1, elapsed, 0, status >= 500 ? 1 : 0);
        if (status >= 500) {
            if (failures.size() == 1000) failures.removeFirst();
            failures.addLast(System.currentTimeMillis());
        }
    }

    public record Lifetime(long calls,long averageMs,long failed,int recentFailures) {}
    public synchronized Lifetime lifetime() {
        long since = System.currentTimeMillis() - 60000;
        while (!failures.isEmpty() && failures.getFirst() < since) failures.removeFirst();
        return new Lifetime(lifetime.calls,lifetime.millis / Math.max(lifetime.calls,1),lifetime.failed,failures.size());
    }

    public synchronized Summary snapshot() {
        HashMap<String, Sample> totals = new HashMap<>();
        ArrayList<Minute> trend = new ArrayList<>();
        long now = Instant.now().getEpochSecond() / 60;
        for (long at = now - WINDOW + 1; at <= now; at++) {
            Map<String, Sample> routes = minutes.getOrDefault(at, Map.of());
            long calls = 0, limited = 0;
            for (Map.Entry<String, Sample> entry : routes.entrySet()) {
                Sample s = entry.getValue();
                Sample total = totals.computeIfAbsent(entry.getKey(), key -> new Sample());
                total.add(s.calls, s.millis, s.limited, s.failed);
                s.times.forEach((ms,count) -> total.times.merge(ms,count,Long::sum));
                calls += s.calls;
                limited += s.limited;
            }
            trend.add(new Minute(at * 60000, calls, limited));
        }
        List<Row> rows = totals.entrySet().stream().map(e -> {
            Sample s = e.getValue();
            return new Row(e.getKey(), s.calls, s.millis / s.calls, s.limited, s.failed, s.percentile(95), s.percentile(99));
        }).sorted(Comparator.comparingLong(Row::calls).reversed()).toList();
        return new Summary(rows, trend);
    }
}

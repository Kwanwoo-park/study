package spring.study.admin.component;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Only route templates are retained. No actual URLs, parameters or member IDs. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ApiMetrics extends OncePerRequestFilter {
    private final NavigableMap<Long, Map<String, Sample>> minutes = new TreeMap<>();
    private static final int WINDOW = 15;
    private static final class Sample {
        long calls, millis, limited, failed;
        void add(long count, long elapsed, long rejected, long errors) {
            calls += count;
            millis += elapsed;
            limited += rejected;
            failed += errors;
        }
    }
    public record Row(String route, long calls, long averageMs, long limited, long failed) {}
    public record Minute(long start, long calls, long limited) {}
    public record Summary(List<Row> routes, List<Minute> trend) {}

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        long start = System.nanoTime();
        boolean failed = false;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException error) {
            failed = true;
            throw error;
        } finally {
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String route = pattern == null ? "매핑 전 요청" : request.getMethod() + " " + pattern;
            record(route, failed ? 500 : response.getStatus(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    synchronized void record(String route, int status, long elapsed) {
        long now = Instant.now().getEpochSecond() / 60;
        minutes.headMap(now - WINDOW + 1).clear();
        var routes = minutes.computeIfAbsent(now, minute -> new HashMap<>());
        routes.computeIfAbsent(route, key -> new Sample()).add(1, elapsed, status == 429 ? 1 : 0, status >= 500 ? 1 : 0);
    }

    public synchronized Summary snapshot() {
        var totals = new HashMap<String, Sample>();
        var trend = new ArrayList<Minute>();
        long now = Instant.now().getEpochSecond() / 60;
        for (long at = now - WINDOW + 1; at <= now; at++) {
            var routes = minutes.getOrDefault(at, Map.of());
            long calls = 0, limited = 0;
            for (var entry : routes.entrySet()) {
                Sample s = entry.getValue();
                totals.computeIfAbsent(entry.getKey(), key -> new Sample()).add(s.calls, s.millis, s.limited, s.failed);
                calls += s.calls;
                limited += s.limited;
            }
            trend.add(new Minute(at * 60000, calls, limited));
        }
        var rows = totals.entrySet().stream().map(e -> {
            var s = e.getValue();
            return new Row(e.getKey(), s.calls, s.millis / s.calls, s.limited, s.failed);
        }).sorted(Comparator.comparingLong(Row::calls).reversed()).toList();
        return new Summary(rows, trend);
    }
}

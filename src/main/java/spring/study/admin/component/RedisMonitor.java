package spring.study.admin.component;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.dto.RedisOverview.Point;
import spring.study.admin.dto.RedisOverview.Target;
import spring.study.admin.dto.RedisStats;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class RedisMonitor {
    private static final long INTERVAL = 30_000;
    private static final long WINDOW = 30 * 60_000;
    private static final long CACHE_MILLIS = 5_000;
    private final Map<Target, Source> sources;

    public RedisMonitor(@Qualifier("redisTemplate") RedisTemplate<String, String> service,
                        @Qualifier("memoRedisTemplate") RedisTemplate<String, String> memo) {
        sources = Map.of(Target.SERVICE, new Source(service), Target.MEMO, new Source(memo));
    }

    @Scheduled(fixedDelay = INTERVAL, initialDelay = 5_000)
    public void sample() {
        overview(Target.SERVICE);
        overview(Target.MEMO);
    }

    public RedisOverview overview(Target target) {
        return sources.get(target).refresh();
    }

    // The main dashboard must never wait for an additional Redis round trip.
    public Map<String, Object> memorySnapshot() {
        RedisOverview latest = sources.get(Target.SERVICE).latest;
        RedisStats.Memory memory = latest.stats() == null ? null : latest.stats().memory();
        if (memory == null || memory.usedBytes() == null || memory.rssBytes() == null) return Map.of("available", false);
        return Map.of("available", true, "usedBytes", memory.usedBytes(), "rssBytes", memory.rssBytes(),
                "sampledAt", latest.sampledAt(), "history", latest.history());
    }

    private record Reading(Double pingMillis, RedisStats stats) {}

    private static Reading read(RedisConnection connection) {
        Double ping = null;
        try {
            long start = System.nanoTime();
            if ("PONG".equals(connection.commands().ping())) ping = (System.nanoTime() - start) / 1_000_000.0;
        } catch (RuntimeException ignored) {
            // PING and INFO can have different ACLs.
        }
        try {
            Properties info = connection.serverCommands().info();
            return new Reading(ping, info == null || info.isEmpty() ? null : RedisStats.from(info));
        } catch (RuntimeException unavailable) {
            return new Reading(ping, null);
        }
    }

    private static final class Source {
        private final RedisTemplate<String, String> redis;
        private final AtomicBoolean refreshing = new AtomicBoolean();
        private volatile RedisOverview latest = new RedisOverview(0, null, null, List.of());

        Source(RedisTemplate<String, String> redis) {
            this.redis = redis;
        }

        RedisOverview refresh() {
            if (!refreshing.compareAndSet(false, true)) return latest;
            try {
                if (System.currentTimeMillis() - latest.sampledAt() < CACHE_MILLIS) return latest;
                Reading reading;
                try {
                    reading = redis.execute((RedisCallback<Reading>) RedisMonitor::read);
                } catch (RuntimeException unavailable) {
                    reading = null;
                }
                long now = System.currentTimeMillis();
                RedisStats stats = reading == null ? null : reading.stats();
                Point point = new Point(now, stats == null ? null : stats.memory().usedBytes(),
                        stats == null ? null : stats.activity().opsPerSecond());
                latest = new RedisOverview(now, reading == null ? null : reading.pingMillis(), stats,
                        append(latest.history(), point));
                return latest;
            } finally {
                refreshing.set(false);
            }
        }
    }

    static List<Point> append(List<Point> history, Point point) {
        ArrayDeque<Point> points = new ArrayDeque<>(history);
        while (!points.isEmpty() && points.getFirst().sampledAt() < point.sampledAt() - WINDOW) points.removeFirst();
        // Manual refreshes replace the current 30-second bucket.
        if (!points.isEmpty() && points.getLast().sampledAt() / INTERVAL == point.sampledAt() / INTERVAL) {
            points.removeLast();
        }
        points.addLast(point);
        return List.copyOf(points);
    }
}

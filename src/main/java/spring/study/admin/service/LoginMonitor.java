package spring.study.admin.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import spring.study.common.component.PrivacyMask;
import spring.study.common.component.RateLimit;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
@Slf4j
public class LoginMonitor {
    private static final RedisScript<Long> COUNT = RedisScript.of(new ClassPathResource("redis/login-security.lua"), Long.class);
    private static final String KEY = "security:{login}:";
    private static final String PENDING = KEY + "pending-alert";
    private static final RedisScript<Long> CLEAR = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);
    private final StringRedisTemplate redis;
    private final ApplicationEventPublisher events;
    private final int threshold;

    public LoginMonitor(StringRedisTemplate redis, ApplicationEventPublisher events,
                        @Value("${security.login.alert-failures:30}") int threshold) {
        this.redis = redis;
        this.events = events;
        if (threshold < 1 || threshold > 10000) throw new IllegalArgumentException("Invalid login alert threshold");
        this.threshold = threshold;
    }

    public static String account(String email) {
        return RateLimit.email(email).substring(6, 18);
    }

    public static String source(String ip) {
        return PrivacyMask.ip(ip) + " · " + RateLimit.digest(RateLimit.ip(ip)).substring(0, 10);
    }

    public void record(String action, String account, String source) {
        try {
            long hour = Instant.now().getEpochSecond() / 3600;
            List<String> keys = List.of(KEY + hour, KEY + "locks", KEY + "failures", KEY + "notified", PENDING);
            Long alert = redis.execute(COUNT, keys, action, account, source, Integer.toString(threshold), UUID.randomUUID().toString());
            if (Long.valueOf(1).equals(alert)) {
                log.warn("Password failure threshold reached in five minutes, threshold={}", threshold);
                events.publishEvent(new Spike());
            }
        } catch (RuntimeException unavailable) {
            log.warn("Login monitoring unavailable");
        }
    }

    public record Spike() {}

    public Optional<String> claimSpike() {
        ValueOperations<String, String> values = redis.opsForValue();
        String alert = values.get(PENDING);
        if (alert == null || !Boolean.TRUE.equals(values.setIfAbsent(
                KEY + "alert-lease", alert, Duration.ofSeconds(30)))) return Optional.empty();
        return alert.equals(values.get(PENDING)) ? Optional.of(alert) : Optional.empty();
    }

    public void completeSpike(String alert) {
        redis.execute(CLEAR, List.of(PENDING), alert);
    }

    public record Activity(String label, long failures, long limits, int sources) {}
    public record Lock(String label, long seconds) {}
    public record Snapshot(Map<String, Long> totals, List<Activity> accounts, List<Activity> sources,
                           List<Lock> locks, int threshold) {
        public String ignoredHeaderRate() {
            long requests = Arrays.stream(spring.study.common.component.IpBlockClientAddress.Route.values())
                    .mapToLong(route -> totals.getOrDefault(route.name(), 0L)).sum();
            if (requests == 0) return "기록 없음";
            return String.format(Locale.ROOT, "%.1f%%", 100.0 * totals.getOrDefault("IGNORED_HEADER", 0L) / requests);
        }
    }

    // Count only unexpired entries, without fetching account labels or scanning the 24 hourly hashes.
    public Long activeLockCount() {
        try {
            return redis.opsForZSet().count(KEY + "locks", Instant.now().getEpochSecond() + 1, Double.POSITIVE_INFINITY);
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return null;
        }
    }

    public Snapshot snapshot() {
        long now = Instant.now().getEpochSecond();
        Map<String, Long> totals = new HashMap<>();
        Map<String, Counts> accounts = new HashMap<>(), sources = new HashMap<>();
        for (int i = 0; i < 24; i++) {
            Map<String, String> fields = redis.<String, String>opsForHash().entries(KEY + (now / 3600 - i));
            fields.forEach((key, value) -> {
                long n = Long.parseLong(value);
                String[] parts = key.split("\\|", 3);
                if (parts.length == 1) totals.merge(key, n, Long::sum);
                else if (parts.length == 3) {
                    String account = parts[1], ip = parts[2];
                    Counts a = accounts.computeIfAbsent(account, k -> new Counts());
                    Counts s = sources.computeIfAbsent(ip, k -> new Counts());
                    switch (parts[0]) {
                        case "failure", "locked" -> {
                            a.failures += n;
                            s.failures += n;
                            a.peers.add(ip);
                            s.peers.add(account);
                        }
                        case "accountLimit" -> a.limits += n;
                        case "ipLimit" -> s.limits += n;
                    }
                }
            });
        }
        Set<ZSetOperations.TypedTuple<String>> locks = redis.opsForZSet()
                .reverseRangeByScoreWithScores(KEY + "locks", now + 1, Double.POSITIVE_INFINITY, 0, 100);
        List<Lock> active = locks.stream().map(row -> new Lock(row.getValue(), row.getScore().longValue() - now)).toList();
        totals.merge("failure", totals.getOrDefault("locked", 0L), Long::sum);
        return new Snapshot(totals, top(accounts), top(sources), active, threshold);
    }

    private static class Counts {
        long failures, limits;
        final Set<String> peers = new HashSet<>();
    }

    private List<Activity> top(Map<String, Counts> counts) {
        return counts.entrySet().stream().map(row -> {
            Counts c = row.getValue();
            return new Activity(row.getKey(), c.failures, c.limits, c.peers.size());
        }).filter(row -> row.failures + row.limits > 0)
                .sorted(Comparator.comparingLong((Activity row) -> row.failures + row.limits).reversed())
                .limit(15).toList();
    }
}

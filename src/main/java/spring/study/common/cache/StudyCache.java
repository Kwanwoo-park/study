package spring.study.common.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
@Slf4j
public class StudyCache {
    private final RedisTemplate<String,String> redis;
    private final ObjectMapper mapper;
    private final Map<String,Counter> counters = new ConcurrentHashMap<>();

    private static final DefaultRedisScript<String> READ = new DefaultRedisScript<>("""
            local value = redis.call('GET', KEYS[1])
            if value and redis.call('PTTL', KEYS[1]) > tonumber(ARGV[2]) then return value end
            if redis.call('SET', KEYS[2], ARGV[1], 'PX', 10000, 'NX') then return '' end
            return value
            """, String.class);
    private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return redis.call('DEL', KEYS[2])
            """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> SIZE = new DefaultRedisScript<>(
            "return redis.call('MEMORY','USAGE',KEYS[1]) or 0", Long.class);

    private static class Counter {
        final LongAdder hits = new LongAdder(), misses = new LongAdder(), failures = new LongAdder();
        volatile String sample;
    }
    public record Stats(long hits, long misses, long failures, Long sampleBytes) {}

    public Map<String,Stats> stats() {
        TreeMap<String, Stats> result = new TreeMap<>();
        counters.forEach((feature,c) -> {
            Long bytes = null;
            if (c.sample != null) {
                try { bytes = redis.execute(SIZE,List.of(c.sample)); }
                catch (DataAccessException ignored) { /* Restricted Redis ACLs may deny MEMORY. */ }
            }
            result.put(feature,new Stats(c.hits.sum(),c.misses.sum(),c.failures.sum(),bytes));
        });
        return result;
    }

    private static List<String> keys(String name) {
        String key = "study:cache:" + name;
        return List.of(key,key + ":loading");
    }

    // Removing the lease as well prevents an in-flight pre-commit snapshot from refilling the cache.
    public void invalidate(String name) {
        try { redis.delete(keys(name)); }
        catch (DataAccessException unavailable) { failed(name); }
    }

    private Counter counter(String name) {
        return counters.computeIfAbsent(name.split(":",2)[0], ignored -> new Counter());
    }

    private void failed(String name) {
        counter(name).failures.increment();
    }

    public <T> T read(String name, int seconds, Class<T> type, Supplier<T> load) {
        List<String> keys = keys(name);
        Counter metric = counter(name);
        metric.sample = keys.get(0);
        String token = UUID.randomUUID().toString();
        String cached;
        try {
            cached = redis.execute(READ,keys,token,String.valueOf(seconds * 200L));
            // Cold miss: give the lease owner a short head start, never wait out its 10 s lease.
            if (cached == null) {
                for (int delay : new int[]{5,10,20}) {
                    if (Thread.currentThread().isInterrupted()) break;
                    java.util.concurrent.locks.LockSupport.parkNanos(delay * 1_000_000L);
                    cached = redis.opsForValue().get(keys.get(0));
                    if (cached != null) break;
                }
            }
            if (cached != null && !cached.isEmpty()) {
                T value = mapper.readValue(cached,type);
                metric.hits.increment();
                return value;
            }
        } catch (DataAccessException | JsonProcessingException invalid) {
            failed(name);
            return load.get();
        }
        metric.misses.increment();
        // A slow refresh must not block the request or let the non-owner publish a snapshot.
        if (cached == null) return load.get();
        boolean stored = false;
        try {
            T value = load.get();
            long ttl = seconds * 1100L + ThreadLocalRandom.current().nextLong(seconds * 100L);
            try {
                redis.execute(STORE,keys,token,mapper.writeValueAsString(value),Long.toString(ttl));
                stored = true;
            } catch (DataAccessException | JsonProcessingException unavailable) { failed(name); }
            return value;
        } finally {
            if (!stored) release(keys.get(1),token);
        }
    }

    public Boolean claim(String key, String token, Duration duration) {
        try { return redis.opsForValue().setIfAbsent(key,token,duration); }
        catch (DataAccessException unavailable) { return null; }
    }

    public void release(String key, String token) {
        try { redis.execute(RELEASE,List.of(key),token); }
        catch (DataAccessException unavailable) { log.debug("Redis lease will expire"); }
    }

    public void runScheduled(String name, Duration duration, Runnable work) {
        String key = "study:job:" + name;
        String token = UUID.randomUUID().toString();
        Boolean acquired = claim(key,token,duration);
        if (Boolean.FALSE.equals(acquired)) return;
        try { work.run(); } // Existing database row locks remain authoritative during outages.
        finally { if (Boolean.TRUE.equals(acquired)) release(key,token); }
    }
}

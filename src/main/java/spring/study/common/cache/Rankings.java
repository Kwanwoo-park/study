package spring.study.common.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
public class Rankings {
    private final RedisTemplate<String,String> redis;
    private final StudyCache cache;
    public record Score(long id, long points) {}

    // A prefix preserves SQL tie order, including the rooftop first-win tie breaker.
    private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>("""
            if redis.call('GET',KEYS[2]) ~= ARGV[1] then return 0 end
            redis.call('DEL',KEYS[1])
            redis.call('ZADD',KEYS[1],-1,'empty')
            redis.call('EXPIRE',KEYS[1],ARGV[2])
            for i=3,#ARGV,2 do redis.call('ZADD',KEYS[1],ARGV[i],ARGV[i+1]) end
            return redis.call('DEL',KEYS[2])
            """, Long.class);

    public List<Score> top(String name, int seconds, Supplier<List<Score>> load) {
        String key = "study:rank:" + name;
        String token = UUID.randomUUID().toString();
        try {
            Set<ZSetOperations.TypedTuple<String>> cached = redis.opsForZSet().reverseRangeWithScores(key,0,300);
            if (cached != null && !cached.isEmpty()) {
                return cached.stream().filter(row -> !"empty".equals(row.getValue()))
                        .map(row -> new Score(Long.parseLong(row.getValue().substring(4)),row.getScore().longValue()))
                        .toList();
            }
        } catch (DataAccessException | IllegalArgumentException | IndexOutOfBoundsException failure) {
            return load.get();
        }
        if (!Boolean.TRUE.equals(cache.claim(key + ":lock", token, Duration.ofSeconds(10)))) return load.get();
        try {
            List<Score> rows = load.get();
            if (rows.size() > 300) return rows;
            List<String> args = new ArrayList<>(List.of(token,Integer.toString(seconds)));
            int order = 9999;
            for (Score row : rows) {
                args.add(Long.toString(row.points()));
                args.add(Integer.toString(order--) + row.id());
            }
            try { redis.execute(STORE,List.of(key,key+":lock"),args.toArray()); }
            catch (DataAccessException unavailable) { /* use the original query result */ }
            return rows;
        } finally { cache.release(key + ":lock",token); }
    }

    public void invalidate(String name) {
        String key = "study:rank:" + name;
        try { redis.delete(List.of(key,key+":lock")); }
        catch (DataAccessException unavailable) { /* bounded by the ranking TTL */ }
    }

    public void changed(String name) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) invalidate(name);
        else TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { invalidate(name); }
        });
    }
}

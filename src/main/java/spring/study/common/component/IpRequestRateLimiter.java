package spring.study.common.component;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class IpRequestRateLimiter {
    // Admission, timestamps and expiry use the same Redis server across app instances.
    private static final DefaultRedisScript<Long> TRY_ACQUIRE = new DefaultRedisScript<>("""
            local limit = 10
            local windowMs = 1000
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local oldest = redis.call('LINDEX', KEYS[1], limit - 1)
            if oldest and now - tonumber(oldest) < windowMs then
                return 0
            end
            redis.call('LPUSH', KEYS[1], now)
            redis.call('LTRIM', KEYS[1], 0, limit - 1)
            redis.call('PEXPIRE', KEYS[1], windowMs)
            return 1
            """, Long.class);

    private final RedisTemplate<String, String> redis;

    public boolean tryAcquire(String address) {
        String key = "http:rate:ip:" + (address == null ? "unknown" : address);
        Long result = redis.execute(TRY_ACQUIRE, List.of(key));
        if (result == null) throw new DataRetrievalFailureException("HTTP rate limit check returned no result");
        return result == 1L;
    }
}

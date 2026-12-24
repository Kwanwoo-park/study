package spring.study.common.component;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.exception.RateLimitUnavailable;

import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class RequestRateLimiter {
    private static final RedisScript<Long> ACQUIRE = RedisScript.of(new ClassPathResource("redis/rate-limit.lua"), Long.class);
    private final RedisTemplate<String, String> redis;

    public void check(RateLimit rule, String subject) {
        check(List.of(rule.forSubject(subject)));
    }

    public void check(List<RateLimit.Bucket> buckets) {
        var keys = new ArrayList<String>(buckets.size());
        var arguments = new ArrayList<String>(buckets.size() * 3);
        for (var bucket : buckets) {
            var rule = bucket.limit();
            keys.add(bucket.key());
            arguments.add(Integer.toString(rule.perSecond));
            arguments.add(Integer.toString(rule.perPeriod));
            arguments.add(Integer.toString(rule.periodSeconds));
        }
        Long retry;
        try {
            retry = redis.execute(ACQUIRE, keys, arguments.toArray());
        } catch (DataAccessException unavailable) {
            throw new RateLimitUnavailable(unavailable);
        }
        if (retry == null) throw new RateLimitUnavailable(null);
        if (retry > 0) {
            if (buckets.size() == 1 && buckets.get(0).limit() == RateLimit.UNKNOWN_ROUTE) {
                throw new RateLimitExceeded(retry, "비회원의 미등록 경로 반복 요청");
            }
            throw new RateLimitExceeded(retry);
        }
    }
}

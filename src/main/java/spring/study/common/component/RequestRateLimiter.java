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
        check(buckets, true);
    }

    // For failure-only budgets. The caller must serialize verification and recording for this subject.
    public void requireAvailable(RateLimit rule, String subject) {
        check(List.of(rule.forSubject(subject)), false);
    }

    private void check(List<RateLimit.Bucket> buckets, boolean record) {
        ArrayList<String> keys = new ArrayList<>(buckets.size());
        ArrayList<String> arguments = new ArrayList<>(buckets.size() * 3);
        for (RateLimit.Bucket bucket : buckets) {
            RateLimit rule = bucket.limit();
            keys.add(bucket.key());
            arguments.add(Integer.toString(rule.perSecond));
            arguments.add(Integer.toString(rule.perPeriod));
            arguments.add(Integer.toString(rule.periodSeconds));
        }
        if (!record) arguments.add("peek");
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
            if (buckets.size() == 1 && buckets.get(0).limit() == RateLimit.ADMIN_VERIFY) {
                throw new RateLimitExceeded(retry, "관리자 추가 인증 5회 실패",
                        "관리자 인증 코드를 5회 잘못 입력했습니다. " + retry + "초 후 다시 시도해 주세요.");
            }
            throw new RateLimitExceeded(retry);
        }
    }
}

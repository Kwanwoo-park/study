package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import spring.study.common.component.RateLimit;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.exception.RateLimitUnavailable;

import java.util.List;
import java.util.UUID;

/** Reserve before BCrypt so simultaneous web and mobile attempts share the same limits. */
@Component
@RequiredArgsConstructor
public class PasswordAttemptLimiter {
    private static final RedisScript<List> SCRIPT =
            RedisScript.of(new ClassPathResource("redis/password-attempt.lua"), List.class);
    private static final String PREFIX = "rate:{requests}:password:";
    private final RedisTemplate<String, String> redis;

    public record Attempt(String id, List<String> keys) {}

    public Attempt reserve(String address, String email) {
        String account = RateLimit.email(email);
        String source = RateLimit.ip(address);
        var attempt = new Attempt(UUID.randomUUID().toString(), List.of(
                PREFIX + "pair:" + source + ":" + account,
                PREFIX + "fail:" + account, PREFIX + "fail:" + source,
                PREFIX + "total:" + account, PREFIX + "total:" + source));
        execute(attempt, "reserve");
        return attempt;
    }

    public void release(Attempt attempt) {
        execute(attempt, "release");
    }

    private void execute(Attempt attempt, String action) {
        List<?> result;
        try {
            result = redis.execute(SCRIPT, attempt.keys(), action, attempt.id());
        } catch (DataAccessException failure) {
            throw new RateLimitUnavailable(failure);
        }
        if (result == null || result.size() != 2) throw new RateLimitUnavailable(null);
        long seconds = ((Number) result.get(0)).longValue();
        if (seconds > 0) {
            String reason = switch (((Number) result.get(1)).intValue()) {
                case 1 -> "같은 IP·계정의 반복 로그인 실패";
                case 2 -> "여러 접속 경로를 합산한 계정 로그인 실패";
                case 3 -> "같은 IP에서 여러 계정 로그인 실패";
                case 4 -> "계정별 로그인 요청 한도";
                default -> "IP별 로그인 요청 한도";
            };
            throw new RateLimitExceeded(seconds, reason);
        }
    }
}

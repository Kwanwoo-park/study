package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.member.dto.PasswordChangedEvent;
import spring.study.admin.service.LoginMonitor;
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
    private final LoginMonitor monitor;

    public record Attempt(String id, List<String> keys, String account, String source) {}

    public Attempt reserve(String address, String email) {
        String account = RateLimit.email(email);
        String source = RateLimit.ip(address);
        Attempt attempt = new Attempt(UUID.randomUUID().toString(), List.of(
                PREFIX + "fail:" + account, PREFIX + "pending:" + account,
                PREFIX + "fail:" + source, PREFIX + "total:" + source,
                PREFIX + "lock:" + account), LoginMonitor.account(email), LoginMonitor.source(address));
        execute(attempt, "reserve");
        return attempt;
    }

    public int failed(Attempt attempt) {
        return execute(attempt, "failure");
    }

    public void succeeded(Attempt attempt) {
        execute(attempt, "success");
    }

    @TransactionalEventListener
    public void passwordChanged(PasswordChangedEvent event) {
        String account = RateLimit.email(event.email());
        redis.delete(List.of(PREFIX + "fail:" + account, PREFIX + "pending:" + account, PREFIX + "lock:" + account));
        monitor.record("reset", LoginMonitor.account(event.email()), "");
    }

    public void release(Attempt attempt) {
        execute(attempt, "release");
    }

    private int execute(Attempt attempt, String action) {
        List<?> result;
        try {
            result = redis.execute(SCRIPT, attempt.keys(), action, attempt.id());
        } catch (DataAccessException failure) {
            throw new RateLimitUnavailable(failure);
        }
        if (result == null || result.size() != 2) throw new RateLimitUnavailable(null);
        long seconds = ((Number) result.get(0)).longValue();
        int detail = ((Number) result.get(1)).intValue();
        if (seconds == 0) {
            if (action.equals("success") || action.equals("failure"))
                monitor.record(action, attempt.account, attempt.source);
            return detail;
        }
        String metric = switch (detail) {
            case 1 -> action.equals("failure") ? "locked" : "accountLimit";
            case 2, 3 -> "ipLimit";
            default -> "busy";
        };
        monitor.record(metric, attempt.account, attempt.source);
        if (detail == 1) {
            String wait = seconds < 60 ? seconds + "초" : seconds / 60 + "분";
            if (seconds > 60 && seconds % 60 != 0) wait += " " + seconds % 60 + "초";
            throw new RateLimitExceeded(seconds, "계정 비밀번호 로그인 5회 실패",
                    "로그인에 5회 실패했습니다. " + wait + " 후 다시 시도하거나 비밀번호를 재설정해 주세요.");
        }
        String reason = switch (detail) {
            case 2 -> "같은 IP에서 여러 계정 로그인 실패";
            case 3 -> "IP별 로그인 요청 한도";
            default -> "계정 비밀번호 확인 중";
        };
        throw new RateLimitExceeded(seconds, reason);
    }
}

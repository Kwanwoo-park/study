package spring.study.mail.component;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.mail.entity.EmailVerificationPurpose;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Verifies and consumes an existing challenge without sending mail or acquiring account locks. */
@Component
@RequiredArgsConstructor
public class EmailCodeVerifier {
    private static final Duration PASSWORD_VERIFIED_TTL = Duration.ofMinutes(10);
    private static final int MAX_ATTEMPTS = 5;
    private static final DefaultRedisScript<Long> DELETE_MATCHING_VALUE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> GRANT_PASSWORD_CHANGE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            redis.call('DEL', KEYS[1])
            redis.call('SET', KEYS[2], ARGV[2], 'EX', ARGV[3])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> RECORD_CODE_FAILURE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
                return 0
            end
            local remaining = redis.call('PTTL', KEYS[1])
            if remaining <= 0 then
                return 0
            end
            local failures = redis.call('INCR', KEYS[2])
            if failures >= tonumber(ARGV[2]) then
                redis.call('DEL', KEYS[1], KEYS[2])
                if #KEYS == 2 then return 0 end
                local stage = redis.call('INCR', KEYS[3])
                redis.call('EXPIRE', KEYS[3], 86400)
                local delays = {300, 900, 3600}
                local seconds = delays[math.min(stage, #delays)]
                redis.call('SET', KEYS[4], '1', 'EX', seconds)
                return seconds
            end
            redis.call('PEXPIRE', KEYS[2], remaining)
            return 0
            """, Long.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final EmailVerificationGuard verificationGuard;

    public static void requirePasswordSession(String session) {
        if (session == null || session.isBlank()) throw invalidCode();
    }

    public void verifyCode(EmailVerificationPurpose purpose, String subject, String email, String code,
                            String browserSessionId) {
        String address = recipientAddress(email).getAddress();
        verificationGuard.requireAllowed(emailDigest(address));
        String codeKey = key(purpose, subject, "code");
        String savedCode = redisTemplate.opsForValue().get(codeKey);
        String prefix = sessionPrefix(browserSessionId);
        if (savedCode == null || code == null || code.isBlank() || !savedCode.startsWith(prefix)) {
            throw invalidCode();
        }
        checkPause(purpose, address);

        String suppliedCode = purpose == EmailVerificationPurpose.EMAIL ? code.trim() : code;
        if (!matchesCode(savedCode.substring(prefix.length()), suppliedCode)) {
            throw recordWrongCode(purpose, address, codeKey, key(purpose, subject, "attempt"), savedCode);
        }

        if (purpose == EmailVerificationPurpose.PASSWORD_CHANGE) {
            requirePasswordSession(browserSessionId);
            Long granted = redisTemplate.execute(GRANT_PASSWORD_CHANGE, List.of(codeKey, key(purpose, subject, "verified")),
                    savedCode, digest(browserSessionId), Long.toString(PASSWORD_VERIFIED_TTL.toSeconds()));
            if (!Long.valueOf(1).equals(granted)) throw invalidCode();
            return;
        }
        if (!deleteMatchingValue(codeKey, savedCode)) throw invalidCode();
    }

    // Keep login and transaction challenges independent of account recovery throttles.
    private String pauseKey(EmailVerificationPurpose purpose, String address) {
        return switch (purpose) {
            case ADMIN_LOGIN, PAYMENT -> null;
            default -> purpose.getKeyPrefix() + "pause:" + emailDigest(address);
        };
    }

    public RuntimeException recordWrongCode(EmailVerificationPurpose purpose, String address, String codeKey,
                                             String attemptKey, String savedCode) {
        String pause = pauseKey(purpose, address);
        List<String> keys = pause == null ? List.of(codeKey, attemptKey) : List.of(codeKey, attemptKey, pause + ":stage", pause);
        Long seconds = redisTemplate.execute(RECORD_CODE_FAILURE, keys, savedCode, Integer.toString(MAX_ATTEMPTS));
        return seconds != null && seconds > 0 ? paused(seconds) : invalidCode();
    }

    private RateLimitExceeded paused(long seconds) {
        return new RateLimitExceeded(seconds, "이메일 인증번호 5회 오류",
                "인증번호를 5회 잘못 입력했습니다. " + ((seconds + 59) / 60) + "분 후 새 번호를 요청해 주세요.");
    }

    public void checkPause(EmailVerificationPurpose purpose, String address) {
        String key = pauseKey(purpose, address);
        if (key == null) return;
        Long seconds = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        if (seconds != null && seconds > 0) throw paused(seconds);
    }

    public static String sessionPrefix(String browserSessionId) {
        return browserSessionId == null ? "" : digest(browserSessionId) + "\n";
    }

    public static boolean matchesCode(String savedDigest, String code) {
        return MessageDigest.isEqual(savedDigest.getBytes(StandardCharsets.UTF_8), digest(code).getBytes(StandardCharsets.UTF_8));
    }

    public boolean deleteMatchingValue(String key, String expectedValue) {
        Long deleted = redisTemplate.execute(DELETE_MATCHING_VALUE, List.of(key), expectedValue);
        return Long.valueOf(1).equals(deleted);
    }

    public static String key(EmailVerificationPurpose purpose, String subject, String part) {
        if (purpose == EmailVerificationPurpose.EMAIL) {
            String suffix = part.equals("attempt") ? "attempts" : part;
            return purpose.getKeyPrefix() + emailDigest(recipientAddress(subject).getAddress()) + ":" + suffix;
        }

        return purpose.getKeyPrefix() + part + ":" + subject;
    }

    public static InternetAddress recipientAddress(String email) {
        if (email == null || email.isBlank() || email.length() > 254 || !email.contains("@")
                || email.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("이메일을 확인해 주세요");
        }
        String address = email.trim();
        try {
            InternetAddress recipient = new InternetAddress(address, true);
            recipient.validate();
            if (!address.equals(recipient.getAddress()) || recipient.getPersonal() != null || recipient.isGroup()) {
                throw new AddressException();
            }
            return recipient;
        } catch (AddressException invalidAddress) {
            throw new IllegalArgumentException("이메일을 확인해 주세요");
        }
    }

    public static String emailDigest(String address) {
        return digest(address.toLowerCase(Locale.ROOT));
    }

    public static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다", exception);
        }
    }

    public static ResponseStatusException invalidCode() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증번호가 만료되었거나 올바르지 않습니다");
    }

}

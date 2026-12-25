package spring.study.common.component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

public enum RateLimit {
    GUEST(10, 120, 60), MEMBER(20, 300, 60), UNKNOWN_ROUTE(0, 20, 60),
    READ(10, 300, 60), WRITE(5, 60, 60),
    SEARCH(4, 0, 0), POST(0, 5, 60), COMMENT(0, 10, 60),
    CHAT_CHUNK(12, 220, 60), UPLOAD(0, 5, 60), TRANSFER(0, 3, 60),
    LOGIN(0, 5, 60), SIGNUP(0, 5, 3600),
    SEND_CODE(0, 3, 300), VERIFY_CODE(0, 5, 300),
    ADMIN_VERIFY(0, 5, 300), RECOVERY_MANAGEMENT(0, 5, 300),
    PAYMENT_SEND(0, 5, 300), PAYMENT_VERIFY(0, 5, 300),
    SSE_CONNECT(0, 10, 60), WS_CONNECT(0, 10, 60), WS_MESSAGE(5, 120, 60);

    final int perSecond;
    final int perPeriod;
    final int periodSeconds;

    RateLimit(int perSecond, int perPeriod, int periodSeconds) {
        this.perSecond = perSecond;
        this.perPeriod = perPeriod;
        this.periodSeconds = periodSeconds;
    }

    public record Bucket(RateLimit limit, String subject) {
        public String key() {
            return "rate:{requests}:" + limit.name() + ":" + subject;
        }
    }

    public Bucket forSubject(String subject) {
        return new Bucket(this, subject);
    }

    public static String ip(String address) {
        return "ip:" + (address == null ? "unknown" : address);
    }

    public static String member(long id) {
        return "member:" + id;
    }

    public static String email(String address) {
        return "email:" + digest(address == null ? "" : address.strip().toLowerCase(Locale.ROOT));
    }

    public static String digest(String normalized) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}

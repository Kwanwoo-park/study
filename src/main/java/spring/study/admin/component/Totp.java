package spring.study.admin.component;

import org.apache.commons.codec.binary.Base32;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;

@Component
public class Totp {
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public Totp(@Value("${security.admin.totp-key:${STUDY_ADMIN_TOTP_KEY:}}") String configured) {
        if (configured.isBlank()) {
            key = null;
            return;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(configured.strip());
            if (bytes.length != 32) throw new IllegalArgumentException();
            key = new SecretKeySpec(bytes, "AES");
        } catch (IllegalArgumentException malformed) {
            throw new IllegalStateException("STUDY_ADMIN_TOTP_KEY must contain 32 Base64-encoded bytes");
        }
    }

    public boolean configured() { return key != null; }

    public record Setup(String manualKey, String encrypted) {
        @Override public String toString() { return "Setup[redacted]"; }
    }

    public Setup generate(long memberId) {
        byte[] secret = new byte[20];
        random.nextBytes(secret);
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, memberId, nonce).doFinal(secret);
            byte[] data = ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
            return new Setup(new Base32().encodeToString(secret), Base64.getEncoder().encodeToString(data));
        } catch (GeneralSecurityException exception) {
            throw unavailable();
        }
    }

    private Cipher cipher(int mode, long memberId, byte[] nonce) throws GeneralSecurityException {
        if (key == null) throw unavailable();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(("admin-totp:v1:" + memberId).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    public long match(long memberId, String encrypted, String input, Instant time) {
        if (input == null || !input.matches("[0-9]{6}")) return -1;
        try {
            byte[] data = Base64.getDecoder().decode(encrypted);
            if (data.length != 48) throw unavailable();
            byte[] nonce = java.util.Arrays.copyOf(data, 12);
            byte[] secret = cipher(Cipher.DECRYPT_MODE, memberId, nonce).doFinal(data, 12, data.length - 12);
            long now = time.getEpochSecond() / 30;
            long matched = -1;
            for (long step = now - 1; step <= now + 1; step++) {
                if (MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.US_ASCII),
                        input.getBytes(StandardCharsets.US_ASCII))) matched = step;
            }
            return matched;
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw unavailable();
        }
    }

    // RFC 6238 with the default authenticator-app profile, 30 seconds and six digits.
    public static String code(byte[] secret, long step) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(secret, "HmacSHA1"));
        byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
        int offset = digest[digest.length - 1] & 15;
        int value = ByteBuffer.wrap(digest, offset, 4).getInt() & 0x7fffffff;
        return String.format(Locale.ROOT, "%06d", value % 1_000_000);
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "인증 앱 설정을 확인할 수 없습니다. 복구 코드를 사용하거나 서버 설정을 확인해 주세요.");
    }
}

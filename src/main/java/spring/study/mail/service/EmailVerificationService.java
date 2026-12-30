package spring.study.mail.service;

import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import spring.study.mail.component.EmailCodeVerifier;
import spring.study.mail.component.EmailVerificationGuard;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.component.RateLimit;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.mail.component.Pop3BounceMailbox;
import spring.study.mail.entity.EmailVerificationAttempt;
import spring.study.mail.entity.EmailVerificationPurpose;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static spring.study.mail.component.EmailCodeVerifier.*;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {
    public static final Duration CODE_TTL = Duration.ofMinutes(5);
    public static final Duration RESEND_COOLDOWN = Duration.ofMinutes(1);
    private static final Duration BOUNCE_PAUSE = Duration.ofHours(24);
    private static final String EMAIL_CODE_CHARACTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final DefaultRedisScript<Long> MARK_REGISTRATION_VERIFIED = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                redis.call('PSETEX', KEYS[1], ARGV[3], ARGV[2])
                return 1
            end
            return 0
            """, Long.class);
    private final RedisTemplate<String, String> redisTemplate;
    private final JavaMailSender emailSender;
    private final Pop3BounceMailbox bounceMailbox;
    private final EmailVerificationGuard verificationGuard;
    private final RequestRateLimiter limits;
    private final EmailCodeVerifier codes;
    private final SecureRandom random = new SecureRandom();

    @Value("${naver.id}")
    private String senderAddress;

    public List<EmailVerificationAttempt> listBlockedEmails() {
        return verificationGuard.listBlocked();
    }

    public void blockEmail(String email) {
        blockAddress(recipientAddress(email).getAddress());
    }

    public void send(EmailVerificationPurpose purpose, String subject, String email, String browserSessionId) {
        send(purpose, subject, email, browserSessionId, "");
    }

    public void sendPayment(String subject, String email, String binding, String details) {
        String saved = redisTemplate.opsForValue().get(key(EmailVerificationPurpose.PAYMENT, subject, "code"));
        if (saved != null && saved.startsWith(sessionPrefix(binding))
                && Boolean.TRUE.equals(redisTemplate.hasKey(key(EmailVerificationPurpose.PAYMENT, subject, "cooldown")))) return;
        send(EmailVerificationPurpose.PAYMENT, subject, email, binding, details);
    }

    private void send(EmailVerificationPurpose purpose, String subject, String email, String browserSessionId, String details) {
        if (purpose == EmailVerificationPurpose.PASSWORD_CHANGE) requirePasswordSession(browserSessionId);
        InternetAddress recipient = recipientAddress(email);
        String address = recipient.getAddress();
        checkSend(purpose, address);
        String codeKey = key(purpose, subject, "code");
        String cooldownKey = key(purpose, subject, "cooldown");

        reserveCooldown(cooldownKey);

        try {
            redisTemplate.delete(List.of(codeKey, key(purpose, subject, "attempt")));

            if (purpose == EmailVerificationPurpose.PASSWORD_CHANGE) {
                redisTemplate.delete(key(purpose, subject, "verified"));
            }

            String code = createCode(purpose);
            sendMessage(purpose, recipient, code, null, details);
            redisTemplate.opsForValue().set(codeKey, sessionPrefix(browserSessionId) + digest(code), CODE_TTL);
        } catch (RuntimeException exception) {
            redisTemplate.delete(codeKey);
            redisTemplate.delete(cooldownKey);

            throw exception;
        }
    }

    public String sendRegistrationCode(String email) {
        InternetAddress recipient = recipientAddress(email);
        String address = recipient.getAddress();
        checkSend(EmailVerificationPurpose.REGISTRATION, address);
        String cooldownKey = key(EmailVerificationPurpose.EMAIL, address, "cooldown");
        reserveCooldown(cooldownKey);

        String attemptId = UUID.randomUUID().toString();
        String code = createCode(EmailVerificationPurpose.REGISTRATION);
        try {
            sendMessage(EmailVerificationPurpose.REGISTRATION, recipient, code, registrationMessageId(attemptId), "");
            redisTemplate.opsForValue().set(
                    key(EmailVerificationPurpose.REGISTRATION, attemptId, "code"),
                    new RegistrationEmail(address, digest(code)).encode(), CODE_TTL);
            return attemptId;
        } catch (RuntimeException exception) {
            redisTemplate.delete(cooldownKey);
            throw exception;
        }
    }

    public void verifyRegistrationCode(String attemptId, String code) {
        if (attemptId == null) throw invalidCode();

        EmailVerificationPurpose purpose = EmailVerificationPurpose.REGISTRATION;
        String codeKey = key(purpose, attemptId, "code");
        String saved = redisTemplate.opsForValue().get(codeKey);
        RegistrationEmail registration = RegistrationEmail.decode(saved);
        if (registration == null || registration.verified()) throw invalidCode();
        limits.check(RateLimit.VERIFY_CODE, RateLimit.email(registration.address()));
        if (code == null || code.isBlank()) throw invalidCode();
        verificationGuard.requireAllowed(emailDigest(registration.address()));
        codes.checkPause(purpose, registration.address());

        if (!matchesCode(registration.codeDigest(), code.trim())) {
            throw codes.recordWrongCode(purpose, registration.address(), codeKey, key(purpose, attemptId, "attempt"), saved);
        }

        rejectBouncedMail(attemptId, registration.address(), codeKey, saved);

        String verified = new RegistrationEmail(registration.address(), "").encode();
        Long completed = redisTemplate.execute(MARK_REGISTRATION_VERIFIED, List.of(codeKey),
                saved, verified, Long.toString(CODE_TTL.toMillis()));
        if (!Long.valueOf(1).equals(completed)) throw invalidCode();
    }

    public String verifiedSignupEmail(String attemptId) {
        return signupEmail(attemptId, true);
    }

    public String pendingSignupEmail(String attemptId) {
        return signupEmail(attemptId, false);
    }

    private String signupEmail(String attemptId, boolean verified) {
        if (attemptId == null) return null;
        String codeKey = key(EmailVerificationPurpose.REGISTRATION, attemptId, "code");
        RegistrationEmail registration = RegistrationEmail.decode(redisTemplate.opsForValue().get(codeKey));
        if (registration == null || registration.verified() != verified) return null;

        String address = registration.address();
        return verificationGuard.isBlocked(emailDigest(address)) ? null : address;
    }

    public boolean consumeRegistration(String attemptId, String email) {
        if (attemptId == null || email == null) return false;

        String codeKey = key(EmailVerificationPurpose.REGISTRATION, attemptId, "code");
        String saved = redisTemplate.opsForValue().get(codeKey);
        RegistrationEmail registration = RegistrationEmail.decode(saved);
        if (registration == null || !registration.verified() || !registration.address().equals(email)) return false;
        verificationGuard.requireAllowed(emailDigest(registration.address()));

        rejectBouncedMail(attemptId, registration.address(), codeKey, saved);
        return codes.deleteMatchingValue(codeKey, saved);
    }

    public void clearRegistration(String attemptId) {
        if (attemptId != null) {
            redisTemplate.delete(key(EmailVerificationPurpose.REGISTRATION, attemptId, "code"));
        }
    }

    private void rejectBouncedMail(String attemptId, String address, String codeKey, String saved) {
        if (bounceMailbox.hasBounced(address, registrationMessageId(attemptId))) {
            pauseDelivery(address);
            codes.deleteMatchingValue(codeKey, saved);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "메일이 반송되어 이 주소로 24시간 동안 발송을 중지합니다.");
        }
    }

    private String registrationMessageId(String attemptId) {
        return "<" + attemptId + "@kwanwoo.site>";
    }

    private void reserveCooldown(String cooldownKey) {
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", RESEND_COOLDOWN))) {
            throw new RateLimitExceeded(Math.max(1, remainingSeconds(cooldownKey)));
        }
    }

    public long registrationResendSeconds(String address) {
        return remainingSeconds(key(EmailVerificationPurpose.EMAIL, address, "cooldown"));
    }

    private long remainingSeconds(String cooldownKey) {
        Long ttl = redisTemplate.getExpire(cooldownKey, TimeUnit.MILLISECONDS);
        return ttl == null ? RESEND_COOLDOWN.toSeconds() : Math.max(0, (ttl + 999) / 1000);
    }

    public String verify(EmailVerificationPurpose purpose, String subject, String email, String code,
                         String browserSessionId) {
        if (browserSessionId == null) throw invalidCode();
        codes.verifyCode(purpose, subject, email, code, browserSessionId);

        byte[] bytes = new byte[32];

        random.nextBytes(bytes);

        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        if (purpose == EmailVerificationPurpose.EMAIL) {
            redisTemplate.opsForValue().set(key(purpose, subject.trim(), "recovery"), digest(token), CODE_TTL);
        } else if (purpose == EmailVerificationPurpose.APPEAL) {
            // Keep one outstanding, single-use proof per member without a writing deadline.
            redisTemplate.opsForValue().set(key(purpose, subject.trim(), "verified"), digest(token));
        } else {
            redisTemplate.opsForValue().set(tokenKey(purpose, token), subject.trim(), CODE_TTL);
        }

        return token;
    }

    public boolean consume(EmailVerificationPurpose purpose, String subject, String email, String token) {
        if (subject == null || subject.isBlank() || token == null || token.isBlank() || token.length() > 100) {
            return false;
        }
        requireAllowedAddress(email);
        if (purpose == EmailVerificationPurpose.EMAIL)
            return codes.deleteMatchingValue(key(purpose, subject.trim(), "recovery"), digest(token));

        if (purpose == EmailVerificationPurpose.APPEAL) {
            return codes.deleteMatchingValue(key(purpose, subject.trim(), "verified"), digest(token));
        }
        return subject.trim().equals(redisTemplate.opsForValue().getAndDelete(tokenKey(purpose, token)));
    }

    public void clearPasswordProofs(Long id, String email) {
        String subject = id.toString();
        redisTemplate.delete(List.of(
                key(EmailVerificationPurpose.ADMIN_LOGIN, subject, "code"),
                key(EmailVerificationPurpose.PAYMENT, subject, "code"),
                key(EmailVerificationPurpose.PASSWORD_CHANGE, subject, "verified"),
                key(EmailVerificationPurpose.PASSWORD_CHANGE, subject, "code"),
                key(EmailVerificationPurpose.EMAIL, email, "code"),
                key(EmailVerificationPurpose.EMAIL, email, "recovery")));
    }

    public void verifyPasswordChange(String memberId, String email, String code, String session) {
        requirePasswordSession(session);
        codes.verifyCode(EmailVerificationPurpose.PASSWORD_CHANGE, memberId, email, code, session);
    }

    public boolean consumePasswordChange(String memberId, String email, String session) {
        requirePasswordSession(session);
        requireAllowedAddress(email);
        return codes.deleteMatchingValue(key(EmailVerificationPurpose.PASSWORD_CHANGE, memberId, "verified"), digest(session));
    }

    public void verifyAdminLogin(String subject, String email, String code, String challenge) {
        codes.verifyCode(EmailVerificationPurpose.ADMIN_LOGIN, subject, email, code, challenge);
    }

    private void checkSend(EmailVerificationPurpose purpose, String address) {
        String hash = emailDigest(address);
        verificationGuard.requireAllowedForSend(hash, address);
        if (Boolean.TRUE.equals(redisTemplate.hasKey("verification:bounce:" + hash)))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "반송된 주소로의 인증 메일 발송이 일시 중지되었습니다.");
        codes.checkPause(purpose, address);
    }

    private void pauseDelivery(String address) {
        redisTemplate.opsForValue().set("verification:bounce:" + emailDigest(address), "1", BOUNCE_PAUSE);
    }

    private void blockAddress(String address) {
        verificationGuard.block(emailDigest(address), address);
    }

    private String createCode(EmailVerificationPurpose purpose) {
        if (purpose == EmailVerificationPurpose.ADMIN_LOGIN || purpose == EmailVerificationPurpose.PAYMENT
                || purpose == EmailVerificationPurpose.APPEAL || purpose == EmailVerificationPurpose.PASSWORD_CHANGE) {
            return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        }

        StringBuilder code = new StringBuilder(8);

        for (int index = 0; index < 8; index++) {
            code.append(EMAIL_CODE_CHARACTERS.charAt(random.nextInt(EMAIL_CODE_CHARACTERS.length())));
        }

        return code.toString();
    }

    private void sendMessage(EmailVerificationPurpose purpose, InternetAddress recipient, String code, String messageId, String details) {
        try {
            MimeMessage message = emailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            String fromAddress = senderAddress.contains("@") ? senderAddress : senderAddress + "@naver.com";

            helper.setTo(recipient);
            helper.setFrom(fromAddress, "Kwanwoo.site");
            helper.setSubject("Kwanwoo.site " + purpose.getTitle());
            helper.setText(verificationBody(purpose, code, details), true);
            if (messageId != null) message.setHeader("Message-ID", messageId);
            emailSender.send(message);
        } catch (MessagingException | UnsupportedEncodingException | MailException exception) {
            if (exception instanceof MailSendException failure && rejectsRecipient(failure, recipient)) {
                pauseDelivery(recipient.getAddress());
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                        "수신 주소가 인증 메일을 거절하여 24시간 동안 발송을 중지합니다.");
            }
            throw new DeliveryFailure(exception);
        }
    }

    private String verificationBody(EmailVerificationPurpose purpose, String code, String details) {
        return """
                <div style="font-family:Arial,sans-serif;line-height:1.6">
                  <h2>%s</h2>
                  <p>%s</p>
                  <p>아래 인증번호를 인증을 요청한 화면에 입력해주세요.</p>
                  <p class="verification-code" style="font-size:24px;font-weight:700;letter-spacing:4px">%s</p>
                  <p>인증번호는 5분 동안 유효합니다. 본인이 요청하지 않았다면 이 메일을 무시해주세요.</p>
                </div>
                """.formatted(purpose.getTitle(), HtmlUtils.htmlEscape(details), code);
    }

    public static final class DeliveryFailure extends IllegalStateException {
        public DeliveryFailure(Exception cause) {
            super("인증 메일을 발송하지 못했습니다", cause);
        }
    }

    private boolean rejectsRecipient(MailSendException failure, InternetAddress recipient) {
        return hasInvalidRecipient(failure.getCause(), recipient)
                || Arrays.stream(failure.getMessageExceptions()).anyMatch(cause -> hasInvalidRecipient(cause, recipient));
    }

    private boolean hasInvalidRecipient(Throwable failure, InternetAddress recipient) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SendFailedException rejected && rejected.getInvalidAddresses() != null
                    && Arrays.asList(rejected.getInvalidAddresses()).contains(recipient)) {
                return true;
            }
        }
        return false;
    }

    private String tokenKey(EmailVerificationPurpose purpose, String token) {
        String part = purpose == EmailVerificationPurpose.EMAIL ? "token:" : "verified:";
        return purpose.getKeyPrefix() + part + digest(token);
    }

    private void requireAllowedAddress(String email) {
        verificationGuard.requireAllowed(emailDigest(recipientAddress(email).getAddress()));
    }

    private record RegistrationEmail(String address, String codeDigest) {
        static RegistrationEmail decode(String value) {
            if (value == null) return null;
            String[] fields = value.split("\n", 2);
            return fields.length == 2 ? new RegistrationEmail(fields[0], fields[1]) : null;
        }

        boolean verified() {
            return codeDigest.isEmpty();
        }

        String encode() {
            return address + "\n" + codeDigest;
        }
    }
}

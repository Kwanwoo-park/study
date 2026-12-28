package spring.study.mail.service;

import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import jakarta.mail.Address;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import spring.study.mail.component.EmailCodeVerifier;
import spring.study.mail.component.EmailVerificationGuard;
import spring.study.mail.component.Pop3BounceMailbox;
import spring.study.mail.entity.EmailVerificationPurpose;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailVerificationServiceTest {
    private static final String EMAIL = "member@example.test";
    private static final String SESSION = "verification-session";
    private final RedisTemplate<String, String> redis = mock();
    private final ValueOperations<String, String> values = mock();
    private final JavaMailSender sender = mock(JavaMailSender.class);
    private final Pop3BounceMailbox bounce = mock(Pop3BounceMailbox.class);
    private final EmailVerificationGuard guard = mock(EmailVerificationGuard.class);
    private final EmailCodeVerifier codes = new EmailCodeVerifier(redis, guard);
    private final EmailVerificationService service = new EmailVerificationService(redis, sender, bounce, guard,
            mock(RequestRateLimiter.class), codes);
    private MimeMessage message;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("1"), eq(EmailVerificationService.RESEND_COOLDOWN))).thenReturn(true);
        message = new MimeMessage((Session) null);
        when(sender.createMimeMessage()).thenReturn(message);
        ReflectionTestUtils.setField(service, "senderAddress", "sender@example.test");
    }

    @ParameterizedTest
    @EnumSource(value = EmailVerificationPurpose.class, names = "REGISTRATION", mode = EnumSource.Mode.EXCLUDE)
    void codesExpireAndProofsAreSingleUseByPurpose(EmailVerificationPurpose purpose) throws Exception {
        String subject = subject(purpose);
        service.send(purpose, subject, EMAIL, SESSION);

        verify(redis).delete(List.of(codeKey(purpose), key(purpose, "attempt")));
        String code = mailedCode();
        assertThat(code).matches(purpose == EmailVerificationPurpose.EMAIL ? "[A-Za-z0-9]{8}" : "\\d{6}");
        String challenge = challenge(code);
        InOrder order = inOrder(sender, values);
        order.verify(sender).send(message);
        order.verify(values).set(codeKey(purpose), challenge, Duration.ofMinutes(5));
        when(values.get(codeKey(purpose))).thenReturn(challenge);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(failureKeys(purpose, codeKey(purpose), key(purpose, "attempt"))), eq(challenge), eq("5"))).thenReturn(0L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(codeKey(purpose))), eq(challenge)))
                .thenReturn(1L, 0L);

        assertThatThrownBy(() -> verifyCode(purpose, "wrong"))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        if (purpose == EmailVerificationPurpose.PASSWORD_CHANGE) {
            String proof = key(purpose, "verified");
            when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(codeKey(purpose), proof)),
                    eq(challenge), eq(digest(SESSION)), eq("600"))).thenReturn(1L, 0L);
            when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(proof)), eq(digest(SESSION))))
                    .thenReturn(1L, 0L);
            assertThatThrownBy(() -> service.verifyPasswordChange(subject, EMAIL, code, "another"))
                    .isInstanceOf(ResponseStatusException.class);
            service.verifyPasswordChange(subject, EMAIL, code, SESSION);
            assertThat(service.consumePasswordChange(subject, EMAIL, "another")).isFalse();
            assertThat(service.consumePasswordChange(subject, EMAIL, SESSION)).isTrue();
            assertThat(service.consumePasswordChange(subject, EMAIL, SESSION)).isFalse();
        } else if (purpose == EmailVerificationPurpose.PAYMENT || purpose == EmailVerificationPurpose.ADMIN_LOGIN) {
            verifyCode(purpose, code);
        } else {
            String token = service.verify(purpose, subject, EMAIL, code, SESSION);
            assertThat(token).hasSize(43);
            boolean appeal = purpose == EmailVerificationPurpose.APPEAL;
            String proofKey = key(purpose, appeal ? "verified" : "recovery");
            if (appeal) verify(values).set(proofKey, digest(token));
            else verify(values).set(proofKey, digest(token), Duration.ofMinutes(5));
            when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(proofKey)), eq(digest(token))))
                    .thenReturn(1L, 0L);
            if (appeal) assertThat(service.consume(purpose, "8", "other@example.test", token)).isFalse();
            assertThat(service.consume(purpose, subject, EMAIL, "wrong-token")).isFalse();
            assertThat(service.consume(purpose, subject, EMAIL, token)).isTrue();
            assertThat(service.consume(purpose, subject, EMAIL, token)).isFalse();
        }
        assertThatThrownBy(() -> verifyCode(purpose, code)).isInstanceOf(ResponseStatusException.class);
        verify(guard, never()).block(anyString(), anyString());
    }

    @ParameterizedTest
    @EnumSource(value = EmailVerificationPurpose.class, names = {"EMAIL", "APPEAL", "PASSWORD_CHANGE"})
    void recoverableChallengesPauseAtTheAttemptLimit(EmailVerificationPurpose purpose) {
        String challenge = challenge("123456");
        when(values.get(codeKey(purpose))).thenReturn(challenge).thenReturn(null);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(failureKeys(purpose, codeKey(purpose), key(purpose, "attempt"))), eq(challenge), eq("5")))
                .thenReturn(300L);

        assertThatThrownBy(() -> verifyCode(purpose, "654321"))
                .isInstanceOfSatisfying(RateLimitExceeded.class, e -> assertThat(e.retryAfter()).isEqualTo("300"));
        assertThatThrownBy(() -> verifyCode(purpose, "123456"))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(guard, never()).block(anyString(), anyString());
        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
        verify(values, never()).set(anyString(), anyString());
    }

    @ParameterizedTest
    @EnumSource(value = EmailVerificationPurpose.class, names = {"EMAIL", "APPEAL"})
    void otherBrowsersCannotVerifyOrSpendAttempts(EmailVerificationPurpose purpose) {
        String code = "123456";
        when(values.get(codeKey(purpose))).thenReturn(challenge(code));

        assertThatThrownBy(() -> service.verify(purpose, subject(purpose), EMAIL, code, "different-session"))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(redis, never()).execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class));
        verify(guard, never()).block(anyString(), anyString());
    }

    @Test
    void sendToOneAddressBeforeActivatingCode() throws Exception {
        String attempt = service.sendRegistrationCode(EMAIL);
        String id = "<" + attempt + "@kwanwoo.site>";
        assertThat(message.getMessageID()).isEqualTo(id);
        assertThat(message.getAllRecipients()).singleElement().hasToString(EMAIL);
        String code = mailedCode();

        InOrder order = inOrder(sender, values);
        order.verify(sender).send(message);
        order.verify(values).set(registrationKey(attempt), EMAIL + "\n" + digest(code), Duration.ofMinutes(5));
    }

    @Test
    void smtpErrorLeavesCodeInactiveAndEmailUnblocked() {
        doThrow(new MailSendException("SMTP failure")).when(sender).send(message);

        assertThatThrownBy(() -> service.sendRegistrationCode(EMAIL)).isInstanceOf(IllegalStateException.class);
        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
        verify(guard, never()).block(anyString(), anyString());
    }

    @ParameterizedTest
    @EnumSource(value = EmailVerificationPurpose.class, names = {"REGISTRATION", "EMAIL"})
    void smtpRejectionBlocksEmailBeforeActivation(EmailVerificationPurpose purpose) throws Exception {
        SendFailedException rejection = new SendFailedException("Recipient rejected", null, null, null,
                new Address[]{new InternetAddress(EMAIL)});
        doThrow(new MailSendException(Map.of(message, rejection))).when(sender).send(message);

        assertThatThrownBy(() -> {
            if (purpose == EmailVerificationPurpose.REGISTRATION) service.sendRegistrationCode(EMAIL);
            else service.send(purpose, subject(purpose), EMAIL, SESSION);
        }).isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verify(guard, never()).block(anyString(), anyString());
        verify(values).set("verification:bounce:" + digest(EMAIL), "1", Duration.ofHours(24));
    }

    @Test
    void cooldownAllowsResendsAndHonorsBlocks() {
        String emailDigest = digest(EMAIL);
        when(values.setIfAbsent(anyString(), eq("1"), eq(EmailVerificationService.RESEND_COOLDOWN)))
                .thenReturn(true, false, true, true);

        service.sendRegistrationCode(" Member@Example.Test ");
        assertThatThrownBy(() -> service.send(EmailVerificationPurpose.EMAIL, EMAIL, EMAIL, SESSION))
                .isInstanceOf(spring.study.common.exception.RateLimitExceeded.class);
        service.send(EmailVerificationPurpose.EMAIL, EMAIL, EMAIL, SESSION);
        service.sendRegistrationCode(EMAIL);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(guard).requireAllowedForSend(emailDigest, EMAIL);
        assertThatThrownBy(() -> service.sendRegistrationCode(EMAIL))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(guard).requireAllowedForSend(emailDigest, "Member@Example.Test");
        verify(guard, never()).block(anyString(), anyString());
        verify(sender, times(3)).send(message);
    }

    @Test
    void manualBlockSharesEmailValidationAndDigest() {
        service.blockEmail(" Member@Example.Test ");
        assertThatThrownBy(() -> service.blockEmail("Member <" + EMAIL + ">"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(guard).block(digest(EMAIL), "Member@Example.Test");
        verifyNoMoreInteractions(guard);
        verifyNoInteractions(sender);
    }

    @Test
    void blockInvalidatesCodeAndPriorProof() {
        String code = "a123A567";
        when(values.get(registrationKey("pending"))).thenReturn(EMAIL + "\n" + digest(code));
        when(values.get(registrationKey("verified"))).thenReturn(EMAIL + "\n");
        when(guard.isBlocked(digest(EMAIL))).thenReturn(true);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(guard).requireAllowed(digest(EMAIL));

        assertThat(service.pendingSignupEmail("pending")).isNull();
        assertThat(service.verifiedSignupEmail("verified")).isNull();
        assertThatThrownBy(() -> service.verifyRegistrationCode("pending", code))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> service.consumeRegistration("verified", EMAIL))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(bounce);
    }

    @Test
    void correctRetryGrantsSingleUseEmailProof() {
        String attempt = "attempt";
        String key = registrationKey(attempt);
        String code = "a123A567";
        String pending = EMAIL + "\n" + digest(code);
        String verified = EMAIL + "\n";
        when(values.get(key)).thenReturn(pending, pending, verified, verified, verified, null);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(failureKeys(EmailVerificationPurpose.REGISTRATION, key, "verification:registration:attempt:" + attempt)), eq(pending), eq("5"))).thenReturn(0L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(key)), eq(pending),
                eq(verified), eq("300000"))).thenReturn(1L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(key)), eq(verified))).thenReturn(1L);

        assertThatThrownBy(() -> service.verifyRegistrationCode(attempt, "b123B567"))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        service.verifyRegistrationCode(attempt, code);
        assertThatThrownBy(() -> service.verifyRegistrationCode(attempt, code))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(service.consumeRegistration(attempt, "another@example.test")).isFalse();
        assertThat(service.consumeRegistration(attempt, EMAIL)).isTrue();
        assertThat(service.consumeRegistration(attempt, EMAIL)).isFalse();
        verify(bounce, times(2)).hasBounced(EMAIL, "<attempt@kwanwoo.site>");
        verify(guard, never()).block(anyString(), anyString());
    }

    @Test
    void attemptLimitTemporarilyPausesSignup() {
        String attempt = "attempt";
        String key = registrationKey(attempt);
        String code = "a123A567";
        String pending = EMAIL + "\n" + digest(code);
        when(values.get(key)).thenReturn(pending).thenReturn(null);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(failureKeys(EmailVerificationPurpose.REGISTRATION, key, "verification:registration:attempt:" + attempt)), eq(pending), eq("5")))
                .thenReturn(300L);

        assertThatThrownBy(() -> service.verifyRegistrationCode(attempt, "b123B567"))
                .isInstanceOfSatisfying(RateLimitExceeded.class, e -> assertThat(e.retryAfter()).isEqualTo("300"));
        assertThatThrownBy(() -> service.verifyRegistrationCode(attempt, code))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(service.consumeRegistration(attempt, EMAIL)).isFalse();
        verify(guard, never()).block(anyString(), anyString());
        verifyNoInteractions(bounce);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bouncePreventsVerificationAndRegistration(boolean verified) {
        String key = registrationKey("attempt");
        String code = "a123A567";
        String value = EMAIL + "\n" + (verified ? "" : digest(code));
        when(values.get(key)).thenReturn(value);
        when(bounce.hasBounced(EMAIL, "<attempt@kwanwoo.site>")).thenReturn(true);

        assertThatThrownBy(() -> {
            if (verified) service.consumeRegistration("attempt", EMAIL);
            else service.verifyRegistrationCode("attempt", code);
        }).isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verify(guard, never()).block(anyString(), anyString());
        verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(key)), eq(value));
    }

    @Test
    void pop3ErrorPreservesVerifiedRegistrationForRetry() {
        String key = registrationKey("attempt");
        String value = EMAIL + "\n";
        when(values.get(key)).thenReturn(value);
        when(bounce.hasBounced(EMAIL, "<attempt@kwanwoo.site>"))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(false);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(key)), eq(value))).thenReturn(1L);

        assertThatThrownBy(() -> service.consumeRegistration("attempt", EMAIL))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(redis, never()).execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(key)), eq(value));
        verify(guard, never()).block(anyString(), anyString());
        assertThat(service.consumeRegistration("attempt", EMAIL)).isTrue();
    }

    private List<String> failureKeys(EmailVerificationPurpose purpose, String code, String attempts) {
        if (purpose == EmailVerificationPurpose.PAYMENT || purpose == EmailVerificationPurpose.ADMIN_LOGIN)
            return List.of(code, attempts);
        String pause = purpose.getKeyPrefix() + "pause:" + digest(EMAIL);
        return List.of(code, attempts, pause + ":stage", pause);
    }

    private String registrationKey(String attempt) {
        return "verification:registration:code:" + attempt;
    }

    private void verifyCode(EmailVerificationPurpose purpose, String code) {
        if (purpose == EmailVerificationPurpose.PASSWORD_CHANGE) {
            service.verifyPasswordChange(subject(purpose), EMAIL, code, SESSION);
        } else if (purpose == EmailVerificationPurpose.PAYMENT) {
            codes.verifyCode(EmailVerificationPurpose.PAYMENT, subject(purpose), EMAIL, code, SESSION);
        } else if (purpose == EmailVerificationPurpose.ADMIN_LOGIN) {
            service.verifyAdminLogin(subject(purpose), EMAIL, code, SESSION);
        } else {
            service.verify(purpose, subject(purpose), EMAIL, code, SESSION);
        }
    }

    private String subject(EmailVerificationPurpose purpose) {
        return purpose == EmailVerificationPurpose.EMAIL ? EMAIL : "7";
    }

    private String codeKey(EmailVerificationPurpose purpose) {
        return key(purpose, "code");
    }

    private String mailedCode() throws Exception {
        Matcher matcher = Pattern.compile("<p class=\"verification-code\"[^>]*>([^<]+)</p>").matcher((String) message.getContent());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String challenge(String code) {
        return digest(SESSION) + "\n" + digest(code);
    }

    private String key(EmailVerificationPurpose purpose, String part) {
        if (purpose == EmailVerificationPurpose.EMAIL) {
            return purpose.getKeyPrefix() + digest(EMAIL) + ":" + (part.equals("attempt") ? "attempts" : part);
        }
        return purpose.getKeyPrefix() + part + ":7";
    }

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

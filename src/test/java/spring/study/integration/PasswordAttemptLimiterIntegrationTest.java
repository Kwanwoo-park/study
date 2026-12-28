package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.component.PasswordAttemptLimiter;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.dto.PasswordChangedEvent;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.admin.service.IpBlockService;
import spring.study.admin.service.LoginMonitor;
import spring.study.admin.facade.LoginSecurityFacade;
import org.springframework.context.ApplicationEventPublisher;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.mail.component.EmailCodeVerifier;
import spring.study.mail.component.EmailVerificationGuard;
import spring.study.mail.component.Pop3BounceMailbox;
import spring.study.mail.service.EmailVerificationService;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("infrastructure")
class PasswordAttemptLimiterIntegrationTest {
    @TempDir Path directory;

    @Test
    void concurrentChecksShareFiveSlotsAndCannotLockAnAccountBeforeVerification() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            PasswordAttemptLimiter web = new PasswordAttemptLimiter(redis, mock(LoginMonitor.class));
            PasswordAttemptLimiter app = new PasswordAttemptLimiter(new StringRedisTemplate(server.connection()),
                    mock(LoginMonitor.class));
            String ip = "203.0.113.5";
            String account = "first@example.test";
            PasswordAttemptLimiter.Attempt first = web.reserve(ip, account);
            ExecutorService workers = Executors.newFixedThreadPool(8);
            try {
                Callable<Boolean> login = () -> {
                    try {
                        app.reserve(ip, " FIRST@example.test ");
                        return true;
                    } catch (RateLimitExceeded cooldown) {
                        assertThat(cooldown.retryAfter()).isEqualTo("1");
                        return false;
                    }
                };
                int admitted = 0;
                for (Future<Boolean> request : workers.invokeAll(Collections.nCopies(8, login))) if (request.get()) admitted++;
                assertThat(admitted).isEqualTo(4);
            } finally {
                workers.shutdownNow();
            }
            PasswordAttemptLimiter.Attempt other = web.reserve(ip, "another@example.test");
            app.release(other);
            assertThat(redis.opsForZSet().size(first.keys().get(2))).isEqualTo(5L);
            assertThatThrownBy(() -> app.reserve(ip, account)).isInstanceOf(RateLimitExceeded.class);
            web.succeeded(first);
            PasswordAttemptLimiter.Attempt replacement = app.reserve(ip, account);
            assertThatThrownBy(() -> web.reserve(ip, account)).isInstanceOf(RateLimitExceeded.class);
            app.release(replacement);
            assertThat(web.failed(web.reserve(ip, account))).isEqualTo(4);
        }
    }

    @Test
    void passwordApprovalIsSessionBoundAndRepeatedMistakesPauseOnlyThatPurpose() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            JavaMailSender sender = mock(JavaMailSender.class);
            EmailVerificationGuard guard = mock(EmailVerificationGuard.class);
            EmailVerificationService mail = new EmailVerificationService(redis, sender, mock(Pop3BounceMailbox.class),
                    guard, mock(RequestRateLimiter.class), new EmailCodeVerifier(redis, guard));
            String email = "owner@example.test";
            EmailVerificationPurpose purpose = EmailVerificationPurpose.PASSWORD_CHANGE;
            String key = purpose.getKeyPrefix() + "code:7";
            String pause = purpose.getKeyPrefix() + "pause:" + RateLimit.digest(email);
            String saved = RateLimit.digest("first") + "\n" + RateLimit.digest("123456");
            redis.opsForValue().set(key, saved, Duration.ofMinutes(5));
            assertThatThrownBy(() -> mail.verifyPasswordChange("7", email, "123456", "other"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            mail.verifyPasswordChange("7", email, "123456", "first");
            assertThat(mail.consumePasswordChange("7", email, "other")).isFalse();
            assertThat(mail.consumePasswordChange("7", email, "first")).isTrue();
            assertThat(mail.consumePasswordChange("7", email, "first")).isFalse();
            for (long seconds : new long[]{300, 900, 3600}) {
                redis.opsForValue().set(key, saved, Duration.ofMinutes(5));
                for (int i = 0; i < 4; i++)
                    assertThatThrownBy(() -> mail.verifyPasswordChange("7", email, "wrong", "first"))
                            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
                assertThatThrownBy(() -> mail.verifyPasswordChange("7", email, "wrong", "first"))
                        .isInstanceOfSatisfying(RateLimitExceeded.class, error ->
                                assertThat(error.retryAfter()).isEqualTo(Long.toString(seconds)));
                assertThat(redis.hasKey(key)).isFalse();
                assertThatThrownBy(() -> mail.send(purpose, "7", email, "first")).isInstanceOf(RateLimitExceeded.class);
                redis.delete(pause);
            }
            verifyNoInteractions(sender);
            verify(guard, never()).block(anyString(), anyString());
        }
    }

    @Test
    void fifthConfirmedFailureLocksTheAccountAcrossIpsAndClientsUntilTimeoutOrReset() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            MemberService members = mock(MemberService.class);
            SecurityMailQueue mail = mock(SecurityMailQueue.class);
            when(members.findAdministrators()).thenReturn(java.util.List.of(Member.builder().id(99L).role(Role.ADMIN).build()));
            doThrow(new IllegalStateException("queue unavailable")).doNothing()
                    .when(mail).enqueueSpike(java.util.List.of(99L));
            ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
            LoginMonitor monitor = new LoginMonitor(redis, events, 4);
            LoginSecurityFacade security = new LoginSecurityFacade(monitor, members, mail);
            doAnswer(call -> { security.retrySpike(); return null; })
                    .when(events).publishEvent(any(LoginMonitor.Spike.class));
            PasswordAttemptLimiter web = new PasswordAttemptLimiter(redis, monitor);
            PasswordAttemptLimiter app = new PasswordAttemptLimiter(new StringRedisTemplate(server.connection()), monitor);
            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
            String email = "target@example.test";
            Member member = Member.builder().email(email).role(Role.USER).pwd(encoder.encode("correct")).build();
            when(members.findMemberOrNull(email)).thenReturn(member);
            PasswordLoginGuard guard = new PasswordLoginGuard(members, encoder, mock(IpBlockService.class), web);
            PasswordAttemptLimiter.Attempt first = app.reserve("192.0.2.1", " TARGET@example.test ");
            assertThat(app.failed(first)).isEqualTo(4);
            for (int i = 2; i <= 4; i++) {
                String source = "192.0.2." + i;
                assertThatThrownBy(() -> guard.authenticate(email, "wrong", source))
                        .isInstanceOf(BadCredentialsException.class).hasMessageContaining((5 - i) + "회");
            }
            assertThatThrownBy(() -> guard.authenticate(email, "wrong", "192.0.2.5"))
                    .isInstanceOfSatisfying(RateLimitExceeded.class, e -> {
                        assertThat(e.retryAfter()).isEqualTo("900");
                        assertThat(e.getMessage()).contains("5회", "15분");
                    });
            String lock = first.keys().get(4);
            LoginMonitor.Snapshot stats = monitor.snapshot();
            assertThat(stats.totals()).containsEntry("failure", 5L).containsEntry("locked", 1L);
            assertThat(stats.accounts().get(0).sources()).isEqualTo(5);
            assertThat(stats.locks()).hasSize(1);
            assertThat(stats.toString()).doesNotContain(email, "192.0.2.1");
            assertThat(redis.hasKey("security:{login}:pending-alert")).isTrue();
            redis.delete("security:{login}:alert-lease");
            security.retrySpike();
            security.retrySpike();
            verify(mail, times(2)).enqueueSpike(java.util.List.of(99L));
            assertThat(redis.hasKey("security:{login}:pending-alert")).isFalse();
            redis.expire(lock, Duration.ofSeconds(57));
            assertThatThrownBy(() -> app.reserve("192.0.2.6", email))
                    .isInstanceOfSatisfying(RateLimitExceeded.class, e ->
                            assertThat(Long.parseLong(e.retryAfter())).isBetween(55L, 57L));
            assertThatThrownBy(() -> guard.authenticate(email, "correct", "192.0.2.1"))
                    .isInstanceOf(RateLimitExceeded.class);
            verify(members, times(4)).findMemberOrNull(email);
            assertThat(redis.getExpire(lock)).isBetween(55L, 57L);
            app.succeeded(app.reserve("192.0.2.1", "neighbor@example.test"));
            redis.expire(lock, Duration.ZERO);
            assertThat(guard.authenticate(email, "correct", "192.0.2.1")).isSameAs(member);

            for (int i = 0; i < 4; i++) app.failed(app.reserve("192.0.2.1", email));
            assertThatThrownBy(() -> app.failed(app.reserve("192.0.2.1", email))).isInstanceOf(RateLimitExceeded.class);
            web.passwordChanged(new PasswordChangedEvent(1L, email));
            assertThat(monitor.snapshot().locks()).isEmpty();
            assertThat(guard.authenticate(email, "correct", "192.0.2.1")).isSameAs(member);
        }
    }

    @Test
    void successesResetAccountFailuresButDoNotEraseSourceLimits() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            PasswordAttemptLimiter limits = new PasswordAttemptLimiter(redis, mock(LoginMonitor.class));
            String account = "target@example.test";
            String source = "198.51.100.3";
            PasswordAttemptLimiter.Attempt first = limits.reserve(source, account);
            limits.failed(first);
            redis.opsForZSet().add(first.keys().get(0), first.id(), 0); // Simulate an expired account failure.
            for (int i = 0; i < 4; i++) assertThat(limits.failed(limits.reserve(source, account))).isEqualTo(4 - i);
            for (int i = 0; i < 6; i++) limits.succeeded(limits.reserve(source, account));
            assertThat(limits.failed(limits.reserve(source, account))).isEqualTo(4);
            for (int i = 0; i < 14; i++) limits.failed(limits.reserve(source, "member" + i + "@example.test"));
            assertThatThrownBy(() -> limits.reserve(source, "new@example.test"))
                    .isInstanceOfSatisfying(RateLimitExceeded.class,
                            e -> assertThat(Long.parseLong(e.retryAfter())).isBetween(290L, 300L));
            assertThatCode(() -> limits.reserve("198.51.100.4", "new@example.test")).doesNotThrowAnyException();
        }
    }
}

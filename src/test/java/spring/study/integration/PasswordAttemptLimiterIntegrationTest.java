package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.component.PasswordAttemptLimiter;

import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;

@Tag("infrastructure")
class PasswordAttemptLimiterIntegrationTest {
    @TempDir Path directory;

    @Test
    void concurrentClientsShareAWindowAndSuccessReleasesOnlyItsOwnReservation() throws Exception {
        try (var server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            var redis = new StringRedisTemplate(server.connection());
            var web = new PasswordAttemptLimiter(redis);
            var app = new PasswordAttemptLimiter(new StringRedisTemplate(server.connection()));
            String ip = "203.0.113.5";
            String account = "first@example.test";
            var first = web.reserve(ip, account);
            var workers = Executors.newFixedThreadPool(8);
            try {
                Callable<Boolean> login = () -> {
                    try {
                        app.reserve(ip, " FIRST@example.test ");
                        return true;
                    } catch (RateLimitExceeded cooldown) {
                        assertThat(Long.parseLong(cooldown.retryAfter())).isBetween(290L, 300L);
                        return false;
                    }
                };
                int admitted = 0;
                for (var request : workers.invokeAll(Collections.nCopies(8, login))) if (request.get()) admitted++;
                assertThat(admitted).isEqualTo(4);
            } finally {
                workers.shutdownNow();
            }
            var other = web.reserve(ip, "another@example.test");
            app.release(other);
            assertThat(redis.opsForZSet().size(first.keys().get(2))).isEqualTo(5L);
            assertThatThrownBy(() -> app.reserve(ip, account)).isInstanceOf(RateLimitExceeded.class);
            assertThat(redis.getExpire(first.keys().get(0))).isBetween(290L, 300L);
            // Age out the window without waiting five minutes.
            for (String key : first.keys()) {
                for (String id : redis.opsForZSet().range(key, 0, -1)) redis.opsForZSet().add(key, id, 0);
            }
            assertThatCode(() -> app.reserve(ip, account)).doesNotThrowAnyException();
        }
    }

    @Test
    void limitsCoverOneAccountAcrossNetworksAndManyAccountsOnOneNetwork() throws Exception {
        try (var server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            var redis = new StringRedisTemplate(server.connection());
            var limits = new PasswordAttemptLimiter(redis);
            String account = "target@example.test";
            var first = limits.reserve("192.0.2.1", account);
            for (int i = 2; i <= 5; i++) limits.reserve("192.0.2." + i, account);
            assertThatThrownBy(() -> limits.reserve("192.0.2.6", account)).isInstanceOf(RateLimitExceeded.class);
            redis.delete(first.keys().get(3)); // simulate expiry of just the short request window
            for (int i = 6; i <= 10; i++) limits.reserve("192.0.2." + i, account);
            assertThatThrownBy(() -> limits.reserve("192.0.2.11", account))
                    .isInstanceOfSatisfying(RateLimitExceeded.class,
                            e -> assertThat(Long.parseLong(e.retryAfter())).isBetween(890L, 900L));

            String source = "198.51.100.3";
            for (int i = 0; i < 20; i++) limits.reserve(source, "member" + i + "@example.test");
            assertThatThrownBy(() -> limits.reserve(source, "new@example.test"))
                    .isInstanceOfSatisfying(RateLimitExceeded.class,
                            e -> assertThat(Long.parseLong(e.retryAfter())).isBetween(290L, 300L));
            assertThatCode(() -> limits.reserve("198.51.100.4", "new@example.test")).doesNotThrowAnyException();
        }
    }
}

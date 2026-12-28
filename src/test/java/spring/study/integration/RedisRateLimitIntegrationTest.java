package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.common.component.RateLimit.Bucket;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;
import static spring.study.common.component.RateLimit.*;

@Tag("infrastructure")
class RedisRateLimitIntegrationTest {
    @TempDir Path directory;

    @Test
    void concurrentSessionsShareBurstLimits() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            RequestRateLimiter web = new RequestRateLimiter(redis);
            RequestRateLimiter mobile = new RequestRateLimiter(new StringRedisTemplate(server.connection()));
            Bucket user = MEMBER.forSubject(member(7));
            web.check(List.of(MEMBER.forSubject(member(8))));
            ArrayList<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                calls.add(() -> allowed(web, user));
                calls.add(() -> allowed(mobile, user));
            }
            ExecutorService workers = Executors.newFixedThreadPool(8);
            try {
                int accepted = 0;
                for (Future<Boolean> result : workers.invokeAll(calls)) if (result.get()) accepted++;
                assertThat(accepted).isEqualTo(20);
            } finally {
                workers.shutdownNow();
            }
            // Age exactly one of the twenty timestamps, keeping the other nineteen inside the second.
            redis.opsForList().set(user.key(), -1, "0");
            assertThat(allowed(mobile, user)).isTrue();
            assertThat(allowed(web, user)).isFalse();

            Bucket guest = GUEST.forSubject(ip("192.0.2.1"));
            for (int i = 0; i < 10; i++) web.check(List.of(guest));
            assertThat(allowed(mobile, guest)).isFalse();
            Thread.sleep(1050);
            assertThat(allowed(web, guest)).isTrue();
            assertThat(redis.getExpire(guest.key())).isBetween(58L, 60L);
        }
    }

    @Test
    void overlappingLimitsWaitLongestWithoutCharge() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            RequestRateLimiter limits = new RequestRateLimiter(redis);
            Bucket user = MEMBER.forSubject(member(10));
            Bucket write = WRITE.forSubject(member(10));
            Bucket transfer = TRANSFER.forSubject(member(10));
            // Seed the rolling windows from the same clock as rate-limit.lua.
            long now;
            try (RedisConnection client = server.connection().getConnection()) {
                now = client.serverCommands().time();
            }
            redis.opsForList().leftPushAll(user.key(), Collections.nCopies(300, Long.toString(now - 40000)));
            redis.opsForList().leftPushAll(transfer.key(), Collections.nCopies(3, Long.toString(now - 10000)));
            assertThatThrownBy(() -> limits.check(List.of(user, write, transfer)))
                    .isInstanceOfSatisfying(RateLimitExceeded.class,
                            error -> assertThat(Long.parseLong(error.retryAfter())).isBetween(48L, 50L));
            assertThat(redis.hasKey(write.key())).isFalse();
            assertThat(redis.opsForList().size(user.key())).isEqualTo(300L);
            redis.opsForList().set(user.key(), -1, "0");
            redis.opsForList().set(transfer.key(), -1, "0");
            limits.check(List.of(user, write, transfer));
            assertThat(redis.opsForList().size(write.key())).isEqualTo(1);
            assertThat(redis.opsForList().size(user.key())).isEqualTo(300);
        }
    }

    @Test
    void accountAndIpHaveIndependentBudgetsAcrossEndpoints() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            RequestRateLimiter limits = new RequestRateLimiter(redis);
            String address = ip("192.0.2.13");
            String account = email("Member@example.test");
            assertThat(account).isEqualTo(email(" member@EXAMPLE.TEST ")).doesNotContain("@");
            for (int i = 0; i < 5; i++) limits.check(List.of(LOGIN.forSubject(address), LOGIN.forSubject(account)));
            assertThat(allowed(limits, LOGIN.forSubject(ip("192.0.2.14")), LOGIN.forSubject(account))).isFalse();
            assertThat(allowed(limits, LOGIN.forSubject(address), LOGIN.forSubject(email("other@example.test")))).isFalse();
            assertThat(redis.hasKey(LOGIN.forSubject(ip("192.0.2.14")).key())).isFalse();
            for (int i = 0; i < 3; i++) limits.check(SEND_CODE, account);
            assertThat(allowed(limits, SEND_CODE.forSubject(account))).isFalse();
            for (int i = 0; i < 5; i++) limits.check(VERIFY_CODE, account);
            assertThat(allowed(limits, VERIFY_CODE.forSubject(account))).isFalse();
            for (int i = 0; i < 5; i++) limits.check(SIGNUP, address);
            assertThatThrownBy(() -> limits.check(SIGNUP, address)).isInstanceOfSatisfying(RateLimitExceeded.class,
                    e -> assertThat(Long.parseLong(e.retryAfter())).isBetween(3598L, 3600L));
            for (int i = 0; i < 5; i++) limits.check(WS_MESSAGE, member(9));
            limits.check(WS_CONNECT, member(9));
            assertThat(allowed(limits, WS_MESSAGE.forSubject(member(9)))).isFalse();
        }
    }

    @Test
    void adminFailuresAreSharedAcrossChannelsAndIndependentOfMailAndEnrollment() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            RequestRateLimiter web = new RequestRateLimiter(redis);
            RequestRateLimiter mobile = new RequestRateLimiter(new StringRedisTemplate(server.connection()));
            String address = email("admin@example.test");
            String account = member(9);
            for (int i = 0; i < 3; i++) web.check(SEND_CODE, address);
            for (int i = 0; i < 5; i++) {
                web.check(VERIFY_CODE, address);
                web.check(RECOVERY_MANAGEMENT, account);
            }
            String key = ADMIN_VERIFY.forSubject(account).key();
            for (int i = 0; i < 6; i++) mobile.requireAvailable(ADMIN_VERIFY, account);
            assertThat(redis.hasKey(key)).isFalse();
            for (int i = 0; i < 5; i++) {
                RequestRateLimiter channel = i % 2 == 0 ? web : mobile;
                channel.requireAvailable(ADMIN_VERIFY, account);
                channel.check(ADMIN_VERIFY, account);
            }
            assertThatThrownBy(() -> mobile.requireAvailable(ADMIN_VERIFY, account))
                    .isInstanceOfSatisfying(RateLimitExceeded.class,
                            error -> assertThat(Long.parseLong(error.retryAfter())).isBetween(298L, 300L));
            web.requireAvailable(ADMIN_VERIFY, member(10));
            redis.opsForList().set(key, -1, "0");
            web.requireAvailable(ADMIN_VERIFY, account);
            assertThat(allowed(web, SEND_CODE.forSubject(address))).isFalse();
            assertThat(allowed(web, VERIFY_CODE.forSubject(address))).isFalse();
        }
    }

    private boolean allowed(RequestRateLimiter limiter, Bucket... buckets) {
        try {
            limiter.check(List.of(buckets));
            return true;
        } catch (RateLimitExceeded rejection) {
            return false;
        }
    }
}

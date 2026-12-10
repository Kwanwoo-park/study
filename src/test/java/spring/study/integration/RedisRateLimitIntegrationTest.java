package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.common.component.IpRequestRateLimiter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("infrastructure")
class RedisRateLimitIntegrationTest {
    @TempDir Path directory;

    @Test
    void sharesTenSlotsAcrossInstancesAndConcurrentRequests() throws Exception {
        try (var server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            var redis = new StringRedisTemplate(server.connection());
            var web = new IpRequestRateLimiter(redis);
            var mobile = new IpRequestRateLimiter(new StringRedisTemplate(server.connection()));
            assertThat(web.tryAcquire("192.0.2.1")).isTrue();

            String address = "192.0.2.2";
            var calls = new ArrayList<Callable<Boolean>>();
            for (int i = 0; i < 10; i++) {
                calls.add(() -> web.tryAcquire(address));
                calls.add(() -> mobile.tryAcquire(address));
            }
            var workers = Executors.newFixedThreadPool(8);
            try {
                int allowed = 0;
                for (var result : workers.invokeAll(calls)) {
                    if (result.get()) allowed++;
                }
                assertThat(allowed).isEqualTo(10);
            } finally {
                workers.shutdownNow();
            }
            assertThat(mobile.tryAcquire("192.0.2.3")).isTrue();

            // Age just the oldest grant. Exactly one slot should reopen.
            String key = "http:rate:ip:" + address;
            redis.opsForList().set(key, -1, "0");
            assertThat(web.tryAcquire(address)).isTrue();
            assertThat(mobile.tryAcquire(address)).isFalse();

            Thread.sleep(1050);
            assertThat(redis.hasKey(key)).isFalse();
            assertThat(mobile.tryAcquire(address)).isTrue();
        }
    }
}

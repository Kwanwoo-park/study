package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.admin.component.RedisMonitor;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.dto.RedisOverview.Target;
import spring.study.admin.dto.RedisStats.Database;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("infrastructure")
class RedisMonitorIntegrationTest {
    @Test
    void samplesIndependentConnectionsWithoutDisclosingKeysOrValues(@TempDir Path directory) throws Exception {
        try (RedisTestServer service = RedisTestServer.start(Files.createDirectory(directory.resolve("service")),
                     RedisTestServer.availablePort(), "no");
             RedisTestServer memo = RedisTestServer.start(Files.createDirectory(directory.resolve("memo")),
                     RedisTestServer.availablePort(), "yes")) {
            StringRedisTemplate primary = new StringRedisTemplate(service.connection());
            StringRedisTemplate drafts = new StringRedisTemplate(memo.connection());
            primary.opsForValue().set("private-key", "private-value", Duration.ofMinutes(1));
            drafts.opsForValue().set("draft", "unsent");
            RedisMonitor monitor = new RedisMonitor(primary, drafts);
            monitor.sample();

            RedisOverview main = monitor.overview(Target.SERVICE);
            assertThat(main.pingMillis()).isNotNull().isNotNegative();
            assertThat(main.stats().memory().usedBytes()).isPositive();
            assertThat(main.stats().databases()).containsExactly(new Database(0, 1, 1));
            assertThat(main.stats().persistence().aofEnabled()).isFalse();
            assertThat(monitor.memorySnapshot()).containsEntry("usedBytes", main.stats().memory().usedBytes());
            assertThat(monitor.overview(Target.SERVICE)).isSameAs(main);
            assertThat(new ObjectMapper().writeValueAsString(main))
                    .doesNotContain("private-key", "private-value", "127.0.0.1", "tcp_port", "run_id", "config_file");

            RedisOverview separate = monitor.overview(Target.MEMO);
            assertThat(separate.stats().databases()).containsExactly(new Database(0, 1, 0));
            assertThat(separate.stats().persistence().aofEnabled()).isTrue();
            assertThat(separate.stats().memory().policy()).isEqualTo("noeviction");
            assertThat(separate.history()).hasSize(1);
            assertThat(primary.opsForValue().get("private-key")).isEqualTo("private-value");
        }
    }
}

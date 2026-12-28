package spring.study.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.memo.dto.MemoDraft;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.repository.MemoDraftRepository;

import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("infrastructure")
class RedisMemoIntegrationTest {
    @TempDir
    Path directory;

    @Test
    void autosaveReportsWhenAofIsDisabled() throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            assertThatThrownBy(repository(server)::requireDurability)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Redis AOF is disabled");
        }
    }

    @Test
    void unflushedDraftAndDueEntrySurviveRedisRestart() throws Exception {
        int port = RedisTestServer.availablePort();
        LocalDateTime time = LocalDateTime.now();
        long now = System.currentTimeMillis();
        MemoResponseDto response = new MemoResponseDto(1L, "제목", "DB에 반영하기 전의 내용", MemoColor.MINT, false, 2L, time, time);
        MemoDraft draft = new MemoDraft(response, 9L, 1L, now, now, 0, 0, false, false, "operation-1");

        try (RedisTestServer server = RedisTestServer.start(directory, port, "yes")) {
            MemoDraftRepository repository = repository(server);
            repository.requireDurability();
            assertThat(repository.lock(1L, "test-lock", 30000)).isTrue();
            repository.store(draft, "test-lock", now, 600);
            repository.unlock(1L, "test-lock");
        }

        try (RedisTestServer server = RedisTestServer.start(directory, port, "yes")) {
            MemoDraftRepository repository = repository(server);
            repository.requireDurability();
            assertThat(repository.find(1L)).contains(draft);
            assertThat(repository.due(now, 5)).containsExactly(1L);
        }
    }

    private MemoDraftRepository repository(RedisTestServer server) {
        return new MemoDraftRepository(new StringRedisTemplate(server.connection()), new ObjectMapper().findAndRegisterModules());
    }
}

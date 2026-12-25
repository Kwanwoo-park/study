package spring.study.admin.component;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.admin.dto.RedisOverview.Point;
import spring.study.admin.dto.RedisOverview.Target;
import spring.study.admin.dto.RedisStats;

import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RedisMonitorTest {
    @Test
    void dashboardSharesTheServiceHistoryWithoutRefreshingRedis() {
        var connection = mock(RedisConnection.class, RETURNS_DEEP_STUBS);
        var info = new Properties();
        info.setProperty("used_memory", "4096");
        info.setProperty("used_memory_rss", "5120");
        when(connection.serverCommands().info()).thenReturn(info);
        var service = mock(StringRedisTemplate.class);
        when(service.execute(ArgumentMatchers.<RedisCallback<Object>>any())).thenAnswer(call ->
                call.<RedisCallback<?>>getArgument(0).doInRedis(connection));
        var monitor = new RedisMonitor(service, mock(StringRedisTemplate.class));
        var reading = monitor.overview(Target.SERVICE);
        assertThat(monitor.memorySnapshot()).containsEntry("history", reading.history())
                .containsEntry("usedBytes", 4096L).containsEntry("rssBytes", 5120L);
        verify(service, times(1)).execute(ArgumentMatchers.<RedisCallback<Object>>any());
    }

    @Test
    void infoRestrictionsAndConnectionFailuresAreDistinct() {
        var connection = mock(RedisConnection.class, RETURNS_DEEP_STUBS);
        when(connection.commands().ping()).thenReturn("PONG");
        var error = new DataAccessResourceFailureException("sensitive server detail");
        when(connection.serverCommands().info()).thenThrow(error);
        var service = mock(StringRedisTemplate.class);
        var memo = mock(StringRedisTemplate.class);
        when(service.execute(ArgumentMatchers.<RedisCallback<Object>>any())).thenAnswer(call ->
                call.<RedisCallback<?>>getArgument(0).doInRedis(connection));
        when(memo.execute(ArgumentMatchers.<RedisCallback<Object>>any())).thenThrow(error);
        var monitor = new RedisMonitor(service, memo);
        monitor.sample();
        var limited = monitor.overview(Target.SERVICE);
        assertThat(limited.pingMillis()).isNotNull();
        assertThat(limited.stats()).isNull();
        assertThat(monitor.memorySnapshot()).containsOnlyKeys("available").containsEntry("available", false);
        var failed = monitor.overview(Target.MEMO);
        assertThat(failed.pingMillis()).isNull();
        assertThat(failed.stats()).isNull();
        assertThat(failed.toString()).doesNotContain("sensitive");
    }

    @Test
    void keepsOnlyTheLatestSamplePerBucketForThirtyMinutes() {
        List<Point> points = List.of();
        for (int i = 0; i <= 400; i++) {
            points = RedisMonitor.append(points, new Point(i * 5_000L, (long) i, 1L));
        }
        assertThat(points.size()).isBetween(60, 61);
        assertThat(points.get(0).sampledAt()).isGreaterThanOrEqualTo(200_000L);
        assertThat(points.get(points.size() - 1).usedBytes()).isEqualTo(400L);
    }

    @Test
    void onlyRecognizedMetricsAreIncludedAndMissingCountersStayUnknown() {
        Properties info = new Properties();
        info.setProperty("db11", "keys=8,expires=1,avg_ttl=7");
        info.setProperty("db2", "keys=2,expires=0");
        info.setProperty("maxmemory_policy", "unexpected");
        info.setProperty("run_id", "private");
        info.setProperty("keyspace_hits", "not a number");
        info.setProperty("keyspace_misses", "0");
        var stats = RedisStats.from(info);
        assertThat(stats.databases()).containsExactly(new RedisStats.Database(2, 2, 0), new RedisStats.Database(11, 8, 1));
        assertThat(stats.activity().hits()).isNull();
        assertThat(stats.activity().misses()).isZero();
        assertThat(stats.memory().maxBytes()).isNull();
        assertThat(stats.toString()).doesNotContain("unexpected", "private");
        info.setProperty("db3", "invalid");
        var partial = RedisStats.from(info);
        assertThat(partial.databases()).isNull();
        assertThat(partial.activity().misses()).isZero();
    }
}

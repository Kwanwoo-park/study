package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import spring.study.chat.service.ChatPresenceService;
import spring.study.common.service.OnlineUserService;
import spring.study.member.entity.Member;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("infrastructure")
class RedisPresenceIntegrationTest {
    @Test
    void onlineCountsDeduplicateDevicesAndWatchingRequiresTheLiveEdge(@TempDir Path directory) throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory, RedisTestServer.availablePort(), "no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            OnlineUserService users = new OnlineUserService(redis);
            users.connectWeb("7");
            users.markMobileActive(7L);
            users.markMobileActive(8L);
            users.disconnectWeb("7");
            assertThat(users.findOnlineMemberIds()).containsExactlyInAnyOrder(7L, 8L);
            users.markMobileInactive(8L);
            assertThat(users.findOnlineMemberIds()).containsExactly(7L);

            ChatPresenceService rooms = new ChatPresenceService(redis);
            Member viewer = Member.builder().id(7L).build();
            rooms.active("a", viewer, true);
            rooms.active("a", viewer, true);
            assertThat(rooms.countActiveConnections()).isOne();
            assertThat(rooms.watching("a", viewer)).isTrue();
            rooms.active("a", viewer, false);
            assertThat(rooms.watching("a", viewer)).isFalse();
            assertThat(rooms.countActiveConnections()).isOne();
            rooms.inactive("a", viewer);
            assertThat(rooms.countActiveConnections()).isZero();
        }
    }
}

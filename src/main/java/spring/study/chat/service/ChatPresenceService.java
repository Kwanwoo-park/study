package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;
import spring.study.member.entity.Member;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class ChatPresenceService {
    private static final String ACTIVE = "chat:active:rooms";
    private static final String WATCHING = "chat:watching:rooms";
    private static final Duration ACTIVE_TTL = Duration.ofMinutes(2);

    private final RedisTemplate<String, String> redisTemplate;

    // Expire inactive pairs even when no administrator is viewing the dashboard.
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 120000)
    public void evictExpired() {
        long now = System.currentTimeMillis();
        ZSetOperations<String, String> rooms = redisTemplate.opsForZSet();
        rooms.removeRangeByScore(ACTIVE, 0, now);

    }

    public long countActiveConnections() {
        Long count = redisTemplate.opsForZSet().count(ACTIVE, System.currentTimeMillis() + 1, Double.POSITIVE_INFINITY);
        return count == null ? 0 : count;
    }

    public void active(String roomId, Member member, boolean atLatest) {
        String key = createKey(roomId, member);
        long expires = System.currentTimeMillis() + ACTIVE_TTL.toMillis();
        ZSetOperations<String, String> rooms = redisTemplate.opsForZSet();
        String device = session();
        rooms.add(ACTIVE, key + ":" + device, expires);
        if (atLatest) {
            rooms.add(WATCHING + ":" + key, device, expires);
            redisTemplate.expire(WATCHING + ":" + key, ACTIVE_TTL.plusSeconds(5));
        } else rooms.remove(WATCHING + ":" + key, device);
    }

    public void inactive(String roomId, Member member) {
        ZSetOperations<String, String> rooms = redisTemplate.opsForZSet();
        String key = createKey(roomId, member);
        String device = session();
        rooms.remove(ACTIVE, key + ":" + device);
        rooms.remove(WATCHING + ":" + key, device);
    }

    public boolean watching(String roomId, Member member) {
        Long count = redisTemplate.opsForZSet().count(WATCHING + ":" + createKey(roomId, member),
                System.currentTimeMillis()+1, Double.POSITIVE_INFINITY);
        return count != null && count > 0;
    }

    private String session() {
        return java.util.Objects.requireNonNullElse(spring.study.chat.client.DeviceIdentity.session(),"web");
    }

    private String createKey(String roomId, Member member) {
        return "chat:room:" + roomId + ":active:" + member.getId();
    }
}

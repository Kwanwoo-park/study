package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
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
        var rooms = redisTemplate.opsForZSet();
        rooms.removeRangeByScore(ACTIVE, 0, now);
        rooms.removeRangeByScore(WATCHING, 0, now);
    }

    public long countActiveConnections() {
        Long count = redisTemplate.opsForZSet().count(ACTIVE, System.currentTimeMillis() + 1, Double.POSITIVE_INFINITY);
        return count == null ? 0 : count;
    }

    public void active(String roomId, Member member, boolean atLatest) {
        String key = createKey(roomId, member);
        long expires = System.currentTimeMillis() + ACTIVE_TTL.toMillis();
        var rooms = redisTemplate.opsForZSet();
        rooms.add(ACTIVE, key, expires);
        if (atLatest) rooms.add(WATCHING, key, expires);
        else rooms.remove(WATCHING, key);
    }

    public void inactive(String roomId, Member member) {
        var rooms = redisTemplate.opsForZSet();
        String key = createKey(roomId, member);
        rooms.remove(ACTIVE, key);
        rooms.remove(WATCHING, key);
    }

    public boolean watching(String roomId, Member member) {
        Double expires = redisTemplate.opsForZSet().score(WATCHING, createKey(roomId, member));
        return expires != null && expires > System.currentTimeMillis();
    }

    private String createKey(String roomId, Member member) {
        return "chat:room:" + roomId + ":active:" + member.getId();
    }
}

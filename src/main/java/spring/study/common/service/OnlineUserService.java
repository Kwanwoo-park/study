package spring.study.common.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OnlineUserService {
    private static final String WEB = "online:active:web";
    private static final String MOBILE = "online:active:mobile";
    private static final String TOTAL_KEY = "online:total";
    private static final Duration WEB_TTL = Duration.ofHours(1L);
    private static final Duration MOBILE_ACTIVITY_TTL = Duration.ofMinutes(5L);

    private final RedisTemplate<String, String> redisTemplate;

    public void connectWeb(String memberId) {
        if (memberId == null)
            return;

        redisTemplate.opsForZSet().add(WEB, memberId, System.currentTimeMillis() + WEB_TTL.toMillis());

        syncOnlineTotal();
    }

    public void disconnectWeb(String memberId) {
        if (memberId == null)
            return;

        redisTemplate.opsForZSet().remove(WEB, memberId);

        syncOnlineTotal();
    }

    public void markMobileActive(Long memberId) {
        if (memberId == null)
            return;

        redisTemplate.opsForZSet().add(MOBILE, memberId.toString(), System.currentTimeMillis() + MOBILE_ACTIVITY_TTL.toMillis());
    }

    public void markMobileInactive(Long memberId) {
        if (memberId == null)
            return;

        redisTemplate.opsForZSet().remove(MOBILE, memberId.toString());

        syncOnlineTotal();
    }

    public Set<Long> findOnlineMemberIds() {
        Set<Long> memberIds = new HashSet<>();

        long now = System.currentTimeMillis();
        for (String key : java.util.List.of(WEB, MOBILE)) {
            var active = redisTemplate.opsForZSet();
            active.removeRangeByScore(key, 0, now);
            var ids = active.rangeByScore(key, now + 1, Double.POSITIVE_INFINITY);
            if (ids != null) ids.forEach(id -> memberIds.add(Long.valueOf(id)));
        }
        return Set.copyOf(memberIds);
    }

    public void syncOnlineTotal() {
        long count = findOnlineMemberIds().size();

        if (count == 0L) {
            redisTemplate.delete(TOTAL_KEY);
            return;
        }

        redisTemplate.opsForValue().set(TOTAL_KEY, Long.toString(count));
    }
}

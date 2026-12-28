package spring.study.common.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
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

    private static final org.springframework.data.redis.core.script.DefaultRedisScript<Long> UPDATE =
            new org.springframework.data.redis.core.script.DefaultRedisScript<>("""
                    local now = tonumber(ARGV[1])
                    for i=1,3 do redis.call('ZREMRANGEBYSCORE',KEYS[i],'-inf',now) end
                    if redis.call('EXISTS',KEYS[3]) == 0 then
                        redis.call('ZUNIONSTORE',KEYS[3],2,KEYS[1],KEYS[2],'AGGREGATE','MAX')
                    end
                    local id = ARGV[2]
                    if id ~= '' then
                        local source = KEYS[tonumber(ARGV[3])]
                        if ARGV[4] == '0' then redis.call('ZREM',source,id)
                        else redis.call('ZADD',source,now+tonumber(ARGV[4]),id) end
                        local expiry = math.max(tonumber(redis.call('ZSCORE',KEYS[1],id) or 0),
                                                tonumber(redis.call('ZSCORE',KEYS[2],id) or 0))
                        if expiry > now then redis.call('ZADD',KEYS[3],expiry,id)
                        else redis.call('ZREM',KEYS[3],id) end
                    end
                    local n = redis.call('ZCARD',KEYS[3])
                    if n == 0 then redis.call('DEL',KEYS[4])
                    else
                        redis.call('EXPIRE',KEYS[3],3660)
                        redis.call('SET',KEYS[4],n,'EX',60)
                    end
                    return n
                    """, Long.class);

    private int update(Object id, String device, Duration ttl) {
        if (id == null) return 0;
        Long total = redisTemplate.execute(UPDATE, java.util.List.of(WEB,MOBILE,"online:active:all",TOTAL_KEY),
                Long.toString(System.currentTimeMillis()),id.toString(),device,Long.toString(ttl.toMillis()));
        return total == null ? 0 : total.intValue();
    }

    public void connectWeb(String memberId) { update(memberId,"1",WEB_TTL); }
    public void disconnectWeb(String memberId) { update(memberId,"1",Duration.ZERO); }
    public void markMobileActive(Long memberId) { update(memberId,"2",MOBILE_ACTIVITY_TTL); }
    public void markMobileInactive(Long memberId) { update(memberId,"2",Duration.ZERO); }
    public int countOnline() { return update("","1",Duration.ZERO); }

    public Set<Long> findOnlineMemberIds() {
        Set<Long> memberIds = new HashSet<>();

        long now = System.currentTimeMillis();
        for (String key : java.util.List.of(WEB, MOBILE)) {
            ZSetOperations<String, String> active = redisTemplate.opsForZSet();
            active.removeRangeByScore(key, 0, now);
            Set<String> ids = active.rangeByScore(key, now + 1, Double.POSITIVE_INFINITY);
            if (ids != null) ids.forEach(id -> memberIds.add(Long.valueOf(id)));
        }
        return Set.copyOf(memberIds);
    }

    public void syncOnlineTotal() { countOnline(); }
}

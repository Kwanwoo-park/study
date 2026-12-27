package spring.study.studio.project;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class ProjectEditors {
    private final RedisTemplate<String,String> redis;
    public record Session(UUID tab, boolean editing) {}

    private static final DefaultRedisScript<String> UPDATE = new DefaultRedisScript<>("""
            local now=tonumber(ARGV[1])
            redis.call('ZREMRANGEBYSCORE',KEYS[1],'-inf',now)
            if ARGV[3]=='true' then redis.call('ZADD',KEYS[1],now+35000,ARGV[2])
            else redis.call('ZREM',KEYS[1],ARGV[2]) end
            redis.call('ZREMRANGEBYRANK',KEYS[1],0,-201)
            redis.call('EXPIRE',KEYS[1],40)
            return table.concat(redis.call('ZRANGE',KEYS[1],0,-1),',')
            """,String.class);

    public Set<Long> update(long project, long member, Session session) {
        try {
            String rows = redis.execute(UPDATE,List.of("study:edit:" + project),Long.toString(System.currentTimeMillis()),
                    member + ":" + session.tab(),Boolean.toString(session.editing()));
            if (rows == null || rows.isEmpty()) return Set.of();
            Set<Long> result = new HashSet<>();
            for (String row : rows.split(",")) result.add(Long.parseLong(row.substring(0,row.indexOf(':'))));
            result.remove(member);
            return result;
        } catch (DataAccessException unavailable) { return Set.of(); }
    }
}

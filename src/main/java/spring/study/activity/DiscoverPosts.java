package spring.study.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.dto.BoardSearchHit;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

import static spring.study.activity.ActivityQueries.*;

@Component
@RequiredArgsConstructor
@Slf4j
public class DiscoverPosts {
    public enum Range { HOUR, TODAY, WEEK, PERSONAL }
    private final JdbcTemplate db;
    private final EntityManager em;
    private final RedisTemplate<String,String> redis;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.StudyCache cache;
    private record Interests(Map<Long,Long> points) {}

    // Version the dirty set so events arriving during a SQL refresh cannot be lost.
    private static final DefaultRedisScript<Long> UPDATE = new DefaultRedisScript<>("""
            if redis.call('GET',KEYS[4]) ~= ARGV[3] then return 0 end
            if (redis.call('GET',KEYS[2]) or '0') ~= ARGV[1] then return 0 end
            if ARGV[2] == 'full' then
                redis.call('DEL',KEYS[1])
                redis.call('ZADD',KEYS[1],-1,'0')
                redis.call('EXPIRE',KEYS[1],45)
            elseif redis.call('EXISTS',KEYS[1]) == 0 then return 0 end
            for i=4,#ARGV,2 do
                if ARGV[i+1]=='0' then redis.call('ZREM',KEYS[1],ARGV[i])
                else redis.call('ZADD',KEYS[1],ARGV[i+1],ARGV[i]) end
            end
            redis.call('ZREMRANGEBYRANK',KEYS[1],0,-302)
            redis.call('DEL',KEYS[3])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> DIRTY = new DefaultRedisScript<>("""
            for _,k in ipairs(KEYS) do
                if redis.call('EXISTS',k)==1 or redis.call('EXISTS',k..':lock')==1 then
                    redis.call('INCR',k..':version')
                    redis.call('EXPIRE',k..':version',90)
                    if redis.call('SCARD',k..':dirty')>=300 then
                        redis.call('DEL',k,k..':dirty')
                    else
                        redis.call('SADD',k..':dirty',ARGV[1])
                        redis.call('EXPIRE',k..':dirty',60)
                    end
                end
            end
            return 1
            """, Long.class);

    static String key(Range range) {
        return "study:popular:v2:" + range + (range == Range.TODAY ? ":" + ServiceTime.today() : "");
    }

    void changed(Activity event) {
        if (cache != null) cache.invalidate("interests:" + event.actor());
        redis.execute(DIRTY,List.of(key(Range.HOUR),key(Range.TODAY),key(Range.WEEK)),event.subject());
    }

    // Undo only the matching action, even if the two records straddle the window boundary.
    private static final String SCORE = """
            select a.subject,
                   count(distinct case when a.kind='VIEW' then a.actor end)
                 + 3*count(distinct case when a.kind='LIKE' then a.actor end)
                 + 5*count(distinct case when a.kind='COMMENT' then a.related end)
                 + 7*count(distinct case when a.kind='SAVE' then a.actor end)
                 + 10*count(distinct case when a.kind='SHARE' then a.actor end) as points
            from activity_event a
            where a.occurred_at between ? and ? and a.kind in ('VIEW','LIKE','COMMENT','SAVE','SHARE')
              and not exists (
                select 1 from activity_event x where x.subject=a.subject and x.actor=a.actor
                and ((a.kind='LIKE' and x.kind='UNLIKE') or (a.kind='SAVE' and x.kind='UNSAVE')
                    or (a.kind='COMMENT' and x.kind='REMOVE_COMMENT' and a.related=x.related))
                and (x.occurred_at>a.occurred_at or (x.occurred_at=a.occurred_at and x.source_offset>a.source_offset)))
            """;

    private Map<Long,Long> scores(long since, long now, Long actor) {
        Map<Long,Long> result = new LinkedHashMap<>();
        db.query(SCORE + (actor == null ? "" : " and a.actor=?") +
                        " group by a.subject order by points desc,a.subject desc limit 300",
                rs -> { result.put(rs.getLong(1),rs.getLong(2)); },
                actor == null ? new Object[]{since, now} : new Object[]{since, now, actor});
        return result;
    }

    private List<Long> ranking(Range range, long now) {
        long since = switch (range) {
            case HOUR -> now - HOUR;
            case TODAY -> start(ServiceTime.today());
            case WEEK, PERSONAL -> now - 7*DAY;
        };
        if (cache == null) return List.copyOf(scores(since,now,null).keySet());
        String key = key(range);
        String token = UUID.randomUUID().toString();
        boolean acquired = false;
        Map<Long,Long> full = null;
        try {
            Set<String> cached = redis.opsForZSet().reverseRange(key,0,299);
            boolean cold = cached == null || cached.isEmpty();
            if (!cold && !Boolean.TRUE.equals(redis.hasKey(key+":dirty"))) return ids(cached);
            acquired = Boolean.TRUE.equals(cache.claim(key+":lock",token,Duration.ofSeconds(10)));
            if (!acquired && !cold) return ids(cached);
            if (acquired) {
                String version = redis.opsForValue().get(key+":version");
                Set<String> dirty = redis.opsForSet().members(key+":dirty");
                ArrayList<String> args = new ArrayList<>(List.of(version == null ? "0" : version,cold ? "full" : "partial",token));
                Map<Long,Long> rows = new LinkedHashMap<>();
                if (cold) {
                    full = scores(since,now,null);
                    rows.putAll(full);
                } else if (dirty != null && !dirty.isEmpty()) {
                    dirty.forEach(id -> rows.put(Long.parseLong(id),0L));
                    ArrayList<Object> values = new ArrayList<>(List.of(since,now));
                    values.addAll(dirty);
                    db.query(SCORE + " and a.subject in (" + String.join(",",Collections.nCopies(dirty.size(),"?"))
                            + ") group by a.subject", rs -> { rows.put(rs.getLong(1),rs.getLong(2)); },values.toArray());
                }
                rows.forEach((id,score) -> { args.add(id.toString()); args.add(score.toString()); });
                redis.execute(UPDATE,List.of(key,key+":version",key+":dirty",key+":lock"),args.toArray());
                if (full != null) return List.copyOf(full.keySet());
                Set<String> result = redis.opsForZSet().reverseRange(key,0,299);
                if (result != null && !result.isEmpty()) return ids(result);
            }
        } catch (DataAccessException | NumberFormatException unavailable) {
            log.debug("Ranking cache unavailable");
        } finally {
            if (acquired) cache.release(key+":lock",token);
        }
        return List.copyOf((full == null ? scores(since,now,null) : full).keySet());
    }

    private List<Long> ids(Set<String> rows) {
        return rows.stream().filter(id -> !"0".equals(id)).map(Long::valueOf).toList();
    }

    private static final String ALLOWED = """
             and b.price=0 and b.visibility=PUBLIC
             and not exists (select m.id from MemberMark m where m.owner=:viewer and m.kind=MUTE
                             and m.target=cast(b.member.id as string))
            """;

    @Transactional(readOnly = true)
    public List<BoardSearchHit> discover(Member viewer, Range range) {
        long now = System.currentTimeMillis();
        Set<Long> candidates = new LinkedHashSet<>();
        Map<Long,Long> mine = Map.of();
        if (range == Range.PERSONAL) {
            mine = cache == null ? scores(now - 30*DAY,now,viewer.getId()) :
                    cache.read("interests:" + viewer.getId(),300,Interests.class,
                            () -> new Interests(scores(now - 30*DAY,now,viewer.getId()))).points();
            if (!mine.isEmpty()) {
                HashMap<Long, Long> authors = new HashMap<>();
                List<Object[]> history = em.createQuery("select b.id,b.member.id from board b where b.id in :ids" + ALLOWED,
                                Object[].class).setParameter("ids",mine.keySet()).setParameter("viewer",viewer).getResultList();
                for (Object[] row : history) authors.merge((Long)row[1],mine.get((Long)row[0]),Long::sum);
                authors.remove(viewer.getId());
                List<Long> favorites = authors.entrySet().stream().sorted(Map.Entry.<Long,Long>comparingByValue().reversed())
                        .limit(8).map(Map.Entry::getKey).toList();
                if (!favorites.isEmpty()) candidates.addAll(em.createQuery("""
                        select b.id from board b where b.member.id in :authors
                        """ + ALLOWED + " order by b.registerTime desc,b.id desc",Long.class)
                        .setParameter("authors",favorites).setParameter("viewer",viewer).setMaxResults(80).getResultList());
            }
        }
        candidates.addAll(ranking(range == Range.PERSONAL ? Range.WEEK : range,now));
        candidates.removeAll(mine.keySet());
        if (candidates.isEmpty()) return List.of();
        // Cached IDs never authorize a read. Recheck publication, audience, price and mute on every response.
        Map<Long, BoardSearchHit> visible = em.createQuery("""
                select new spring.study.board.dto.BoardSearchHit(b.id,b.member.name,substring(b.content,1,120))
                from board b where b.id in :ids
                """ + ALLOWED + (range == Range.PERSONAL ? " and b.member<>:viewer" : ""),BoardSearchHit.class)
                .setParameter("ids",candidates).setParameter("viewer",viewer).getResultList().stream()
                .collect(Collectors.toMap(BoardSearchHit::boardId, hit -> hit));
        return candidates.stream().map(visible::get).filter(Objects::nonNull).limit(12).toList();
    }
}

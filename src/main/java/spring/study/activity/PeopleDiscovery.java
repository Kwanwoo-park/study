package spring.study.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.cache.StudyCache;
import spring.study.member.entity.Member;

import java.util.*;

@Component
@RequiredArgsConstructor
public class PeopleDiscovery {
    private final EntityManager em;
    private final RedisTemplate<String,String> redis;
    private final StudyCache cache;
    public record Person(long id, String name, long mutual) {}
    private record Candidates(List<Long> ids) {}
    private static final String VISIBLE = """
            from follow mine, follow peer
            where mine.follower=:me and peer.following=mine.following and peer.follower<>:me
              and peer.follower.visibility=PUBLIC and mine.following.visibility=PUBLIC
              and not exists (select f.id from follow f where f.follower=:me and f.following=peer.follower)
              and not exists (select m.id from MemberMark m where m.owner=:me and m.kind=MUTE
                              and (m.target=cast(peer.follower.id as string) or m.target=cast(mine.following.id as string)))
            """;
    private static final DefaultRedisScript<String> COMMON = new DefaultRedisScript<>("""
            local result={}
            for i,key in ipairs(KEYS) do
                if redis.call('EXISTS',key)==0 then return nil end
                if i>1 then result[i-1]=redis.call('SINTERCARD',2,KEYS[1],key) end
            end
            return table.concat(result,',')
            """,String.class);
    private static final DefaultRedisScript<Long> SETS = new DefaultRedisScript<>("""
            for _,key in ipairs(KEYS) do redis.call('DEL',key) end
            for i=1,#ARGV,2 do redis.call('SADD',KEYS[tonumber(ARGV[i])],ARGV[i+1]) end
            for _,key in ipairs(KEYS) do redis.call('EXPIRE',key,120) end
            return 1
            """,Long.class);

    private Candidates candidates(Member me) {
        List<Long> ids = em.createQuery("select distinct peer.follower.id " + VISIBLE + " order by peer.follower.id",Long.class)
                .setParameter("me",me).setMaxResults(32).getResultList();
        if (ids.size() <= 6) return new Candidates(ids);
        ArrayList<Long> all = new ArrayList<>(ids);
        all.add(0,me.getId());
        List<String> keys = all.stream().map(id -> "study:following:" + id).toList();
        try {
            String common = redis.execute(COMMON,keys);
            if (common == null) {
                // Bound the graph per person, not per request.
                List<Object[]> rows = em.createQuery("""
                        select x.ownerId,x.otherId from (
                            select f.follower.id as ownerId,f.following.id as otherId,
                                   row_number() over(partition by f.follower.id order by f.id desc) as position
                            from follow f where f.follower.id in :ids and f.following.visibility=PUBLIC
                        ) x where x.position<=256
                        """,Object[].class).setParameter("ids",all).getResultList();
                ArrayList<String> args = new ArrayList<>();
                for (Object[] row : rows) {
                    args.add(Integer.toString(all.indexOf(row[0])+1));
                    args.add(row[1].toString());
                }
                redis.execute(SETS,keys,args.toArray());
                common = redis.execute(COMMON,keys);
            }
            if (common == null) return new Candidates(ids);
            String[] values = common.split(",");
            HashMap<Long, Integer> score = new HashMap<>();
            for (int i=0;i<ids.size();i++) score.put(ids.get(i),Integer.valueOf(values[i]));
            return new Candidates(ids.stream().sorted(Comparator.comparing(score::get,Comparator.reverseOrder())).limit(16).toList());
        } catch (DataAccessException unavailable) { return new Candidates(ids); }
    }

    @Transactional(readOnly = true)
    public List<Person> suggest(Member me) {
        List<Long> ids = cache.read("people:" + me.getId(),90,Candidates.class,() -> candidates(me)).ids();
        if (ids.isEmpty()) return List.of();
        // Do not expose cached relationships, stale names, hidden profiles or muted intermediaries.
        List<Object[]> rows = em.createQuery("select peer.follower,count(mine) " + VISIBLE +
                        " and peer.follower.id in :ids group by peer.follower order by count(mine) desc,peer.follower.id",
                Object[].class).setParameter("me",me).setParameter("ids",ids).getResultList();
        return rows.stream().filter(row -> !((Member)row[0]).isAccessBlocked()).limit(6).map(row -> {
            Member member = (Member)row[0];
            return new Person(member.getId(),member.getName(),(Long)row[1]);
        }).toList();
    }
}

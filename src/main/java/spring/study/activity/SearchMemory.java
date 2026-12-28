package spring.study.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.board.dto.BoardSearchHit;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.MemberDeletedEvent;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.*;

@Component
@RequiredArgsConstructor
public class SearchMemory {
    private final RedisTemplate<String,String> redis;
    private final EntityManager em;

    public record Popular(String term, Integer yesterday) {}
    public record History(boolean available, boolean enabled, List<String> searches,
                          List<BoardSearchHit> posts, List<Popular> popular) {}
    public enum Action { ENABLE, DISABLE, CLEAR, SEARCH }
    public record Change(Action action, String query) {}

    private static final DefaultRedisScript<Long> REMEMBER = new DefaultRedisScript<>("""
            if redis.call('EXISTS',KEYS[1])==0 then return 0 end
            redis.call('LREM',KEYS[2],0,ARGV[1])
            redis.call('LPUSH',KEYS[2],ARGV[1])
            redis.call('LTRIM',KEYS[2],0,ARGV[2])
            redis.call('EXPIRE',KEYS[2],2592000)
            redis.call('EXPIRE',KEYS[1],7776000)
            return 1
            """,Long.class);
    private static final DefaultRedisScript<Long> TREND = new DefaultRedisScript<>("""
            if redis.call('SCARD',KEYS[1])>=30 then return 0 end
            if redis.call('SADD',KEYS[1],redis.sha1hex(KEYS[1]..':'..ARGV[1]))==0 then return 0 end
            redis.call('EXPIRE',KEYS[1],172800)
            redis.call('ZINCRBY',KEYS[2],1,ARGV[1])
            redis.call('ZREMRANGEBYRANK',KEYS[2],0,-1001)
            redis.call('EXPIRE',KEYS[2],172800)
            return 1
            """,Long.class);
    private static final DefaultRedisScript<Long> SETTINGS = new DefaultRedisScript<>("""
            if ARGV[1]=='ENABLE' then redis.call('SET',KEYS[1],'yes','EX',7776000)
            else
                redis.call('DEL',KEYS[2],KEYS[3])
                if ARGV[1]=='DISABLE' then redis.call('DEL',KEYS[1]) end
            end
            return 1
            """,Long.class);

    private String key(long id) { return "study:recent:" + id; }

    @EventListener
    public void view(ViewRecorder.View view) {
        if (!view.publicFree()) return;
        String key = key(view.viewer());
        try { redis.execute(REMEMBER,List.of(key,key+":posts"),Long.toString(view.post()),"29"); }
        catch (DataAccessException ignored) { /* optional history */ }
    }

    @TransactionalEventListener
    public void remove(MemberDeletedEvent event) {
        String key = key(event.memberId());
        try { redis.delete(List.of(key,key+":posts",key+":terms")); }
        catch (DataAccessException ignored) { /* expires */ }
    }

    private static final String VISIBLE = """
             and b.visibility=PUBLIC and b.price=0
             and not exists (select m.id from MemberMark m where m.owner=:viewer and m.kind=MUTE
                             and m.target=cast(b.member.id as string))
            """;

    private List<String> visible(Member me, Collection<String> terms) {
        if (terms.isEmpty()) return List.of();
        List<String> available = em.createQuery("""
                select distinct t.term from SearchTerm t, board b
                where t.boardId=b.id and t.term in :terms and locate(t.term,lower(b.content))>0
                """ + VISIBLE,String.class).setParameter("terms",terms).setParameter("viewer",me).getResultList();
        return terms.stream().filter(available::contains).toList();
    }

    private List<BoardSearchHit> posts(Member me, String key) {
        List<Long> ids = redis.opsForList().range(key+":posts",0,29).stream().map(Long::valueOf).toList();
        if (ids.isEmpty()) return List.of();
        List<BoardSearchHit> rows = em.createQuery("""
                select new spring.study.board.dto.BoardSearchHit(b.id,b.member.name,substring(b.content,1,80))
                from board b where b.id in :ids
                """ + VISIBLE,BoardSearchHit.class).setParameter("ids",ids).setParameter("viewer",me).getResultList();
        return rows.stream().sorted(Comparator.comparingInt(row -> ids.indexOf(row.boardId()))).toList();
    }

    private List<String> top(Member me, String day) {
        Set<String> words = redis.opsForZSet().reverseRangeByScore("study:trend:" + day,3,Double.POSITIVE_INFINITY,0,50);
        return visible(me,words).stream().limit(10).toList();
    }

    private List<Popular> popular(Member me) {
        LocalDate today = ServiceTime.today();
        List<String> words = top(me,today.toString());
        if (words.isEmpty()) return List.of();
        List<String> yesterday = top(me,today.minusDays(1).toString());
        return words.stream().map(word -> new Popular(word,yesterday.contains(word) ? yesterday.indexOf(word)+1 : null)).toList();
    }

    @Transactional(readOnly = true)
    public History history(Member me, Change change) {
        String key = key(me.getId());
        try {
            if (change != null && change.action()!=null) {
                if (change.action()==Action.SEARCH) {
                    String term = Objects.toString(change.query(),"").strip().toLowerCase(Locale.ROOT);
                    if (term.matches("[\\p{L}][\\p{L}\\p{N}]{1,39}") && !visible(me,List.of(term)).isEmpty()) {
                        String daily = "study:trend:" + ServiceTime.today();
                        redis.execute(TREND,List.of(daily+":"+me.getId(),daily),term);
                        redis.execute(REMEMBER,List.of(key,key+":terms"),term,"9");
                    }
                } else redis.execute(SETTINGS,List.of(key,key+":terms",key+":posts"),change.action().name());
            }
            boolean enabled = Boolean.TRUE.equals(redis.hasKey(key));
            return new History(true,enabled,enabled ? visible(me,redis.opsForList().range(key+":terms",0,9)) : List.of(),
                    enabled ? posts(me,key) : List.of(),popular(me));
        } catch (DataAccessException unavailable) {
            return new History(false,false,List.of(),List.of(),List.of());
        }
    }
}

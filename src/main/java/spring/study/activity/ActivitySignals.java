package spring.study.activity;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.common.cache.StudyCache;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.MemberDeletedEvent;

import java.time.*;
import java.util.*;
import java.util.stream.IntStream;

@Component
@RequiredArgsConstructor
@Slf4j
public class ActivitySignals {
    public record Projected(Activity activity) {}
    public record Estimates(long daily, long weekly, long monthly, long reportSignals, long transferSignals) {}

    private final RedisTemplate<String,String> redis;
    private final DiscoverPosts posts;
    private final StudyCache cache;

    private static final DefaultRedisScript<Long> TRACK = new DefaultRedisScript<>("""
            redis.call('PFADD',KEYS[1],ARGV[1])
            redis.call('EXPIRE',KEYS[1],2764800)
            redis.call('SETBIT',KEYS[2],ARGV[2],1)
            redis.call('EXPIRE',KEYS[2],7862400)
            return 1
            """, Long.class);

    @TransactionalEventListener
    public void projected(Projected row) {
        Activity event = row.activity();
        try {
            switch (event.kind()) {
                case VIEW, LIKE, UNLIKE, COMMENT, REMOVE_COMMENT, SAVE, UNSAVE, SHARE -> posts.changed(event);
                case REPORT, CLOSE_REPORT, TRANSFER, REVERSE -> watch(event);
                default -> { }
            }
            switch (event.kind()) {
                case SIGNUP, LOGIN, BOARD, VIEW, LIKE, COMMENT, SAVE, SHARE, TALK, IMAGE, TODO, DIARY, MEMO, REPORT, TRANSFER -> {
                    LocalDate day = Instant.ofEpochMilli(event.occurredAt()).atZone(ServiceTime.ZONE).toLocalDate();
                    if (day.isBefore(ServiceTime.today().minusDays(29))) return;
                    redis.execute(TRACK,List.of("study:active:" + day,bitmap(event.actor(),day)),
                            Long.toString(event.actor()),Integer.toString(day.getDayOfMonth()-1));
                }
                default -> { }
            }
        } catch (DataAccessException unavailable) {
            log.debug("Activity projection unavailable; original event retained");
        }
    }

    private static String bitmap(long id, LocalDate day) {
        return "study:days:" + id + ":" + YearMonth.from(day);
    }

    @TransactionalEventListener
    public void removed(MemberDeletedEvent deleted) {
        long id = deleted.memberId();
        cache.invalidate("interests:" + id);
        try {
            redis.delete(IntStream.range(0,5).mapToObj(n -> bitmap(id,ServiceTime.today().minusMonths(n))).toList());
        } catch (DataAccessException ignored) { /* expires automatically */ }
    }

    public List<Integer> days(long member) {
        LocalDate now = ServiceTime.today();
        try {
            String bits = redis.execute(new DefaultRedisScript<>("""
                    local value = ''
                    for i=0,30 do value=value..redis.call('GETBIT',KEYS[1],i) end
                    return value
                    """, String.class),List.of(bitmap(member,now)));
            return IntStream.rangeClosed(1,now.getDayOfMonth()).filter(i -> bits.charAt(i-1)=='1').boxed().toList();
        } catch (DataAccessException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"활동 달력을 불러오지 못했습니다.");
        }
    }

    private long count(int days) {
        LocalDate today = ServiceTime.today();
        String[] keys = IntStream.range(0,days).mapToObj(i -> "study:active:" + today.minusDays(i)).toArray(String[]::new);
        return redis.opsForHyperLogLog().size(keys);
    }

    public Optional<Estimates> estimates() {
        try {
            long now = System.currentTimeMillis();
            return Optional.of(new Estimates(count(1),count(7),count(30),
                    redis.opsForZSet().count("study:watch:report",now+1,Double.POSITIVE_INFINITY),
                    redis.opsForZSet().count("study:watch:transfer",now+1,Double.POSITIVE_INFINITY)));
        } catch (DataAccessException unavailable) { return Optional.empty(); }
    }

    // Members are distinct-party:event pairs. Removing one event preserves the party's other actions.
    private static final DefaultRedisScript<Long> WINDOW = new DefaultRedisScript<>("""
            local now, window = tonumber(ARGV[1]),tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE',KEYS[1],'-inf',now-window)
            if ARGV[5]=='remove' then
                redis.call('ZREM',KEYS[1],ARGV[4])
                redis.call('SET',KEYS[3],'1','PX',window)
            elseif tonumber(ARGV[3])>now-window and redis.call('EXISTS',KEYS[3])==0 then
                redis.call('ZADD',KEYS[1],ARGV[3],ARGV[4])
            end
            redis.call('ZREMRANGEBYRANK',KEYS[1],0,-257)
            redis.call('PEXPIRE',KEYS[1],window)
            redis.call('ZREMRANGEBYSCORE',KEYS[2],'-inf',now)
            redis.call('ZREM',KEYS[2],KEYS[1])
            local rows = redis.call('ZREVRANGE',KEYS[1],0,255,'WITHSCORES')
            local seen, n = {},0
            for i=1,#rows,2 do
                local party = string.match(rows[i],'^[^:]+')
                if not seen[party] then n=n+1; seen[party]=true end
                if n==tonumber(ARGV[6]) then
                    redis.call('ZADD',KEYS[2],tonumber(rows[i+1])+window,KEYS[1])
                    redis.call('ZREMRANGEBYRANK',KEYS[2],0,-1001)
                    redis.call('EXPIRE',KEYS[2],3600)
                    break
                end
            end
            return n
            """,Long.class);

    private void watch(Activity e) {
        boolean report = e.kind()==Activity.Kind.REPORT || e.kind()==Activity.Kind.CLOSE_REPORT;
        boolean remove = e.kind()==Activity.Kind.CLOSE_REPORT || e.kind()==Activity.Kind.REVERSE;
        String id = report ? String.valueOf(e.related()) : e.subject();
        String group = report ? "study:watch:report" : "study:watch:transfer";
        long now = System.currentTimeMillis();
        if (e.occurredAt() < now - ActivityQueries.HOUR || (!report && e.occurredAt() < now-5*ActivityQueries.MINUTE)) return;
        record Window(String key,String party,int minutes,int threshold) {}
        String actor = String.valueOf(e.actor()), other = String.valueOf(e.related());
        ArrayList<Window> rules = new ArrayList<>();
        if (report) {
            rules.add(new Window("target:" + e.subject(),actor,10,5));
            rules.add(new Window("from:" + actor,id,5,20));
            if (e.subject().startsWith("MEMBER:")) rules.add(new Window("member:" + e.subject(),actor,60,10));
        } else {
            rules.add(new Window("out:" + actor,id,5,10));
            rules.add(new Window("spread:" + actor,other,5,5));
            rules.add(new Window("in:" + other,actor,5,5));
        }
        for (Window rule : rules) {
            String key = group + ":" + rule.key();
            redis.execute(WINDOW,List.of(key,group,key+":closed:"+id),Long.toString(now),
                    Long.toString(rule.minutes()*60000L),Long.toString(e.occurredAt()),rule.party()+":"+id,
                    remove ? "remove" : "add",Integer.toString(rule.threshold()));
        }
    }
}

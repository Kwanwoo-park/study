package spring.study.activity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;

import java.time.LocalDate;
import java.util.*;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ActivityQueries {
    static final long MINUTE = 60_000, HOUR = MINUTE * 60, DAY = HOUR * 24;
    private final JdbcTemplate db;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.StudyCache cache;

    static long start(LocalDate date) {
        return date.atStartOfDay(ServiceTime.ZONE).toInstant().toEpochMilli();
    }

    private static final String ACTIONS = """
            kind in ('SIGNUP','LOGIN','BOARD','VIEW','LIKE','COMMENT','SAVE','SHARE','TALK','IMAGE',
                     'TODO','DIARY','MEMO','REPORT','TRANSFER')
            """;

    public record Summary(long daily, long weekly, long monthly, long returning, long yesterday,
                          long signedUp, long published, long notifications, Map<String,Long> features,
                          Chat chat, List<Alert> alerts) {}
    public record Chat(long rooms, long authors, long texts, long images, long lastMinute, List<Long> hourly) {}

    private record Totals(long daily, long weekly, long monthly, long returning, long yesterday,
                          long signedUp, long published, Map<String,Long> features) {}

    public Summary summary(long now) {
        Totals totals = cache == null ? totals(now) : cache.read("active:" + ServiceTime.today(),45,Totals.class,() -> totals(now));
        Chat chat = cache == null ? chat(now) : cache.read("chat",8,Chat.class,() -> chat(now));
        return new Summary(totals.daily,totals.weekly,totals.monthly,totals.returning,totals.yesterday,
                totals.signedUp,totals.published,totals.features.getOrDefault("NOTIFICATION",0L),
                totals.features,chat,alerts(now));
    }

    private Totals totals(long now) {
        long today = start(ServiceTime.today());
        long[] active = db.queryForObject("""
                select count(distinct case when occurred_at>=? then actor end),
                       count(distinct case when occurred_at>=? then actor end),
                       count(distinct actor),
                       count(distinct case when occurred_at>=? and occurred_at<? then actor end)
                from activity_event where occurred_at>=? and
                """ + ACTIONS,
                (rs,n) -> new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4)},
                today,today-6*DAY,today-DAY,today,today-29*DAY);
        long returning = db.queryForObject("""
                select count(*) from (select actor from activity_event where occurred_at>=? and
                """ + ACTIONS + " group by actor having min(occurred_at)<? and max(occurred_at)>=?) retained",
                Long.class, today-DAY, today, today);
        long[] funnel = db.queryForObject("""
                select count(distinct s.actor),count(distinct b.actor) from activity_event s
                left join activity_event b on b.actor=s.actor and b.kind='BOARD' and b.occurred_at>=s.occurred_at
                where s.kind='SIGNUP' and s.occurred_at>=?
                """, (rs,n) -> new long[]{rs.getLong(1),rs.getLong(2)}, today-29*DAY);
        Map<String, Long> features = counts(today, now, null);
        return new Totals(active[0],active[1],active[2],returning,active[3],funnel[0],funnel[1],features);
    }

    public Map<String,Long> counts(long from, long through, Long actor) {
        LinkedHashMap<String, Long> result = new LinkedHashMap<>();
        String filter = actor == null ? "" : " and actor=? and " + ACTIONS;
        db.query("select kind,count(*) from activity_event where occurred_at between ? and ?" + filter
                        + " group by kind order by count(*) desc",
                rs -> { result.put(rs.getString(1),rs.getLong(2)); },
                actor == null ? new Object[]{from, through} : new Object[]{from,through,actor});
        return result;
    }

    private Chat chat(long now) {
        ArrayList<Long> series = new ArrayList<>(Collections.nCopies(24,0L));
        long first = now - DAY;
        db.query("""
                select bucket,count(*) from (
                  select floor((occurred_at-?)/3600000.0) as bucket from activity_event
                  where kind in ('TALK','IMAGE') and occurred_at>=? and occurred_at<?
                ) hours_by_event group by bucket
                """, rs -> { series.set(rs.getInt(1),rs.getLong(2)); }, first, first, now);
        return db.queryForObject("""
                select count(distinct subject),count(distinct actor),
                       count(case when kind='TALK' then 1 end),count(case when kind='IMAGE' then 1 end),
                       count(case when occurred_at>=? then 1 end)
                from activity_event where kind in ('TALK','IMAGE') and occurred_at between ? and ?
                """, (rs,n) -> new Chat(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getLong(5),series),
                now-MINUTE,now-HOUR,now);
    }

    public record Alert(String rule, String label, long reference, long total, String link,
                        @JsonIgnore String key, @JsonIgnore int threshold) {
        boolean sameSignal(Alert other) {
            return rule.equals(other.rule) && key.equals(other.key);
        }

        boolean triggeredBy(Activity event) {
            if (total != threshold) return false;
            if (event.kind()==Activity.Kind.REPORT) {
                return switch (rule) {
                    case "TARGET","MEMBER" -> key.equals(event.subject());
                    case "REPORTER" -> key.equals(Long.toString(event.actor()));
                    default -> false;
                };
            }
            return switch (rule) {
                case "OUT","SPREAD" -> key.equals(Long.toString(event.actor()));
                case "IN" -> key.equals(String.valueOf(event.related()));
                default -> false;
            };
        }
    }

    public List<Alert> alerts(long now) {
        List<Alert> result = new ArrayList<>();
        String open = """
                from activity_event a where a.kind='REPORT' and a.occurred_at between ? and ?
                and not exists (select 1 from activity_event c where c.kind='CLOSE_REPORT'
                    and c.subject=a.subject and c.related=a.related)
                """;
        reports(result, "TARGET","10분간 동일 대상 신고자",5,now-10*MINUTE,now,open);
        reports(result, "MEMBER","1시간 회원 신고자",10,now-HOUR,now,open+" and a.subject like 'MEMBER:%'");
        db.query("select a.actor,max(a.related),count(*) " + open + " group by a.actor having count(*)>=20 limit 20",
                rs -> { result.add(report("REPORTER","5분간 동일 신고자 접수",rs.getString(1),rs.getLong(2),rs.getLong(3),20)); },
                now-5*MINUTE,now);
        String transfers = """
                from activity_event a where a.kind='TRANSFER' and a.occurred_at between ? and ?
                and not exists (select 1 from activity_event c where c.kind='REVERSE' and c.subject=a.subject)
                """;
        db.query("select a.actor,max(a.subject),count(*),count(distinct a.related) " + transfers +
                        " group by a.actor having count(*)>=10 or count(distinct a.related)>=5 limit 20",
                rs -> {
                    if (rs.getLong(3)>=10) result.add(transfer("OUT","5분간 반복 이체·결제",rs.getString(1),rs.getLong(2),rs.getLong(3),10));
                    if (rs.getLong(4)>=5) result.add(transfer("SPREAD","5분간 송금 대상 수",rs.getString(1),rs.getLong(2),rs.getLong(4),5));
                },now-5*MINUTE,now);
        db.query("select a.related,max(a.subject),count(distinct a.actor) " + transfers +
                        " group by a.related having count(distinct a.actor)>=5 limit 20",
                rs -> { result.add(transfer("IN","5분간 입금 상대 수",rs.getString(1),rs.getLong(2),rs.getLong(3),5)); },
                now-5*MINUTE,now);
        return result;
    }

    private void reports(List<Alert> result, String rule, String label, int threshold, long start, long now, String filter) {
        db.query("select a.subject,max(a.related),count(distinct a.actor) " + filter
                        + " group by a.subject having count(distinct a.actor)>=? limit 20",
                rs -> { result.add(report(rule,label,rs.getString(1),rs.getLong(2),rs.getLong(3),threshold)); },
                start,now,threshold);
    }

    private Alert report(String rule, String label, String key, long id, long total, int threshold) {
        return new Alert(rule,label,id,total,"/admin/report?reportId="+id,key,threshold);
    }

    private Alert transfer(String rule, String label, String key, long id, long total, int threshold) {
        return new Alert(rule,label,id,total,"/admin/kafka#activity",key,threshold);
    }
}

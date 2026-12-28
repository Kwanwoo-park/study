package spring.study.studio.ops;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.Admin;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.component.*;
import spring.study.admin.dto.RedisOverview;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

@Component
@RequiredArgsConstructor
@Slf4j
public class OpsMonitor {
    private final DataSource source;
    private final OpsStore store;
    private final NotificationService notifications;
    private final RedisMonitor redis;
    private final Admin kafka;
    private final ApiMetrics metrics;
    private volatile AlertSample sample = new AlertSample(null, Set.of());
    private final Map<String,Long> lastSent=new HashMap<>();
    private Long buildId;
    private long nextSize;

    public record Pool(int active,int idle,int waiting,int max) {}
    public record Slow(String query,long calls,long averageMs) {}
    public record AlertSample(LocalDateTime checkedAt, Set<String> alerts) {}
    public AlertSample sample() { return sample; }

    public Pool pool() {
        try {
            HikariDataSource data = source.unwrap(HikariDataSource.class);
            HikariPoolMXBean pool = data.getHikariPoolMXBean();
            return pool==null?null:new Pool(pool.getActiveConnections(),pool.getIdleConnections(),
                    pool.getThreadsAwaitingConnection(),data.getMaximumPoolSize());
        } catch(SQLException ex) { return null; }
    }

    public List<Slow> slow() {
        try {
            return new JdbcTemplate(source).query("""
                    SELECT LEFT(DIGEST_TEXT,180),COUNT_STAR,ROUND(AVG_TIMER_WAIT/1000000000)
                    FROM performance_schema.events_statements_summary_by_digest
                    WHERE SCHEMA_NAME=DATABASE() AND DIGEST_TEXT IS NOT NULL AND AVG_TIMER_WAIT>=100000000
                    ORDER BY AVG_TIMER_WAIT DESC LIMIT 10
                    """,(r,n)->new Slow(r.getString(1),r.getLong(2),r.getLong(3)));
        } catch(org.springframework.dao.DataAccessException ex) { return null; }
    }

    @Scheduled(initialDelay=15000,fixedDelay=30000)
    public void capture() {
        Long bytes=null;
        if(System.currentTimeMillis()>=nextSize) {
            nextSize=System.currentTimeMillis()+3600000;
            try {
                bytes=new JdbcTemplate(source).queryForObject("""
                        SELECT SUM(data_length+index_length) FROM information_schema.tables WHERE table_schema=DATABASE()
                        """,Long.class);
            } catch(org.springframework.dao.DataAccessException ex) { log.debug("DB 크기 조회 미지원"); }
        }
        buildId=store.capture(buildId,bytes);
    }

    @Scheduled(initialDelay=20000,fixedDelay=20000)
    public void check() {
        Set<String> current=new LinkedHashSet<>();
        if(metrics.lifetime().recentFailures()>=5) current.add("1분간 API 5xx 5건 이상");
        for (RedisOverview.Target target : RedisOverview.Target.values()) {
            if(redis.overview(target).pingMillis()==null) current.add("Redis "+target+" 연결 실패");
        }
        try { kafka.describeCluster().nodes().get(3,TimeUnit.SECONDS); }
        catch(InterruptedException ex) { Thread.currentThread().interrupt(); return; }
        catch(Exception ex) { current.add("Kafka 연결 실패"); }
        long now=System.currentTimeMillis();
        Set<String> previous = sample.alerts();
        List<String> changed = current.stream().filter(a->!previous.contains(a) && now-lastSent.getOrDefault(a,0L)>=300000).toList();
        sample = new AlertSample(ServiceTime.now(), Set.copyOf(current));
        if(!changed.isEmpty()) {
            String message="운영 경보 · "+String.join(", ",changed);
            for (Member admin : store.admins()) {
                try { notifications.createUngrouped(admin,message,Group.ADMIN,"/admin/operations"); }
                catch(RuntimeException failure) { log.warn("운영 경보 전송 실패",failure); }
            }
            changed.forEach(a->lastSent.put(a,now));
        }
    }
}

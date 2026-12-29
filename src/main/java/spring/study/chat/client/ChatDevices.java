package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.member.entity.Member;

import java.time.Duration;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ChatDevices {
    public record Settings(String label, String os, String version, Boolean messages, Boolean calls, Boolean online) {}
    public record Device(String id, String label, String platform, String os, String version, boolean messages, boolean calls,
                         boolean online, boolean current, long seenAt) {}
    public record Release(String latest, String minimum, String url, String notes, String maintenance) {}
    public record Alerts(boolean messages, boolean calls, boolean online) {}
    private final JdbcTemplate db;
    private final Environment env;

    public static String session() {
        String id = DeviceIdentity.session();
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return id;
    }

    private String safe(String text, int limit) {
        if (text == null) return "";
        String value = text.strip();
        if (value.length() > limit || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("기기 정보를 확인해 주세요.");
        return value;
    }

    public Release release(String maintenance) {
        String prefix = "chat.release." + DeviceIdentity.platform().toLowerCase(Locale.ROOT) + ".";
        String notice = maintenance == null ? env.getProperty("chat.maintenance","") : maintenance;
        return new Release(env.getProperty(prefix+"latest",""),env.getProperty(prefix+"minimum",""),
                env.getProperty(prefix+"url",""),env.getProperty(prefix+"notes",""),notice);
    }

    public List<Device> register(Member me, Settings request) {
        String id = session();
        String platform = DeviceIdentity.platform();
        String label = safe(request.label(),80);
        db.update("""
                insert into chat_device(session_id,owner_id,platform,app_version,os_version,label,notify_chat,notify_call,share_presence,seen_at)
                values(?,?,?,?,?,?,?,?,?,?) on duplicate key update
                platform=values(platform),app_version=values(app_version),os_version=values(os_version),seen_at=values(seen_at),
                label=coalesce(?,label),notify_chat=coalesce(?,notify_chat),notify_call=coalesce(?,notify_call),
                share_presence=coalesce(?,share_presence)
                """, id, me.getId(),platform,safe(request.version(),40),safe(request.os(),60),label.isBlank()?platform:label,
                !Boolean.FALSE.equals(request.messages()),!Boolean.FALSE.equals(request.calls()),Boolean.TRUE.equals(request.online()),
                System.currentTimeMillis(),label.isBlank()?null:label,request.messages(),request.calls(),request.online());
        return list(me);
    }

    public List<Device> list(Member me) {
        String id = session();
        return db.query("select * from chat_device where owner_id=? order by seen_at desc limit 50",
                (r,n) -> new Device(r.getString("session_id"),r.getString("label"),r.getString("platform"),
                        r.getString("os_version"),r.getString("app_version"),r.getBoolean("notify_chat"),
                        r.getBoolean("notify_call"),r.getBoolean("share_presence"),
                        id.equals(r.getString("session_id")),r.getLong("seen_at")),me.getId());
    }

    public boolean permits(Long owner, String session, boolean call) {
        Alerts alerts = alerts(owner, session);
        return call ? alerts.calls() : alerts.messages();
    }

    public Alerts alerts(Long owner, String session) {
        if (session == null) return new Alerts(true, true, false);
        return db.query("select notify_chat,notify_call,share_presence from chat_device where session_id=? and owner_id=?",
                r -> r.next() ? new Alerts(r.getBoolean(1), r.getBoolean(2), r.getBoolean(3)) : new Alerts(true, true, false), session, owner);
    }

    public boolean visible(long owner) {
        return db.queryForObject("select count(*) from chat_device where owner_id=? and share_presence=true and seen_at>?",
                Long.class,owner,System.currentTimeMillis()-100_000) > 0;
    }

    public Map<String,Object> summary() {
        long since=System.currentTimeMillis()-86_400_000;
        return Map.of(
            "clients",db.queryForList("select platform,app_version,count(*) as clients from chat_device where seen_at>? group by platform,app_version order by clients desc limit 50",since),
            "issues",db.queryForList("select category,platform,app_version,count(*) as reports from chat_client_issue where created_at>? group by category,platform,app_version order by reports desc limit 50",since),
            "calls",db.queryForList("select outcome,count(*) as participants,sum(recoveries) as recoveries,sum(device_count) as transfers,avg(rtt_ms) as mean_rtt,avg(loss_percent) as mean_loss from chat_call_log where started_at>? group by outcome",since),
            "files",db.queryForMap("select count(*) as files,coalesce(sum(bytes_saved),0) as retained_bytes from chat_attachment where expires_at>?",System.currentTimeMillis())
        );
    }

    public void issue(String category, String version) {
        if (category==null || !Set.of("SYNC","CALL","UPLOAD","NOTIFICATION","LOGIN").contains(category)) throw new IllegalArgumentException();
        db.update("insert into chat_client_issue(platform,app_version,category,created_at) values(?,?,?,?)",
                DeviceIdentity.platform(), safe(version,40),category,System.currentTimeMillis());
    }

    @org.springframework.context.event.EventListener
    public void revoke(spring.study.jwt.dto.DeviceSessionRevoked event) {
        db.update("delete from chat_device where session_id=?",event.sessionId());
    }

    @Scheduled(fixedDelay=3600000)
    public void cleanup() {
        db.update("delete from chat_device where seen_at<?", System.currentTimeMillis()-Duration.ofDays(90).toMillis());
    }
}

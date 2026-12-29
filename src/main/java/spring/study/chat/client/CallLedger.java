package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.domain.*;
import spring.study.chat.dto.CallTakenEvent;
import spring.study.chat.repository.AudioCallStateStore;
import spring.study.member.entity.Member;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CallLedger {
    private final JdbcTemplate db;
    private final ApplicationEventPublisher events;
    private final AudioCallStateStore calls;

    public record Entry(String id, String roomId, boolean video, boolean outgoing, String outcome,
                        long startedAt, Long answeredAt, Long endedAt, int recoveries, int transfers,
                        Integer rttMs, Double lossPercent) {}
    public record Active(String id, boolean video, boolean takeover, List<String> joined) {}
    public record Quality(Integer rttMs, Double lossPercent) {}

    @Transactional
    public void start(AudioCall call, Member from, List<Member> to) {
        long now = System.currentTimeMillis();
        // The Redis key expires before the history. A later group cannot reuse it.
        db.update("insert into chat_call_identity(call_key,started_at) values(?,?)",call.callId(),now);
        ArrayList<Member> all = new ArrayList<>(to);
        all.add(from);
        for (Member m : all) {
            boolean outgoing = m == from;
            db.update("""
                insert into chat_call_log(owner_id,call_key,room_key,video,outgoing,outcome,started_at,last_seen)
                values(?,?,?,?,?,?,?,?)
                """,m.getId(),call.callId(),call.roomId(),call.video(),outgoing,outgoing?"DIALING":"INVITED",now,now);
        }
    }

    @Transactional
    public void answer(AudioCall call, Member m, boolean transfer) {
        long now=System.currentTimeMillis();
        db.update("""
            update chat_call_log set outcome='ACTIVE',answered_at=coalesce(answered_at,?),ended_at=null,
            last_seen=?,device_count=device_count+? where call_key=? and (owner_id=? or outcome='DIALING')
            """,now,now,transfer?1:0,call.callId(),m.getId());
        silence(call,m);
    }

    private void silence(AudioCall call,Member m) {
        events.publishEvent(new CallTakenEvent(m.getEmail(), call.roomId(), call.callId()));
    }

    @Transactional
    public void leave(AudioCall call,Member m,boolean ended,String reason) {
        if(m!=null) {
            db.update("update chat_call_log set outcome=?, ended_at=? where call_key=? and owner_id=? and ended_at is null",
                    reason,System.currentTimeMillis(),call.callId(),m.getId());
            silence(call,m);
        }
        if(ended) finish(call.callId());
    }

    private void finish(String id) {
        db.update("""
            update chat_call_log set ended_at=?,outcome=case when outcome='INVITED' then 'MISSED'
            when outcome='DIALING' then 'UNANSWERED' else 'ENDED' end where call_key=? and ended_at is null
            """,System.currentTimeMillis(),id);
    }

    public void refresh(AudioCall call,Member m,boolean recovered) {
        db.update("update chat_call_log set last_seen=?,recoveries=recoveries+? where call_key=? and owner_id=? and ended_at is null",
                System.currentTimeMillis(),recovered?1:0,call.callId(),m.getId());
    }

    public void quality(Member m,String id,Quality q) {
        if ((q.rttMs()!=null && (q.rttMs()<0 || q.rttMs()>60000)) ||
                (q.lossPercent()!=null && (!Double.isFinite(q.lossPercent()) || q.lossPercent()<0 || q.lossPercent()>100)))
            throw new IllegalArgumentException("통화 품질 범위 오류");
        db.update("update chat_call_log set rtt_ms=?,loss_percent=? where call_key=? and owner_id=? and answered_at is not null",
                q.rttMs(),q.lossPercent(),id,m.getId());
    }

    public List<Entry> history(Member me) {
        return history(me, null);
    }

    public List<Entry> history(Member me, String room) {
        String filter = room == null ? "" : " and room_key=?";
        Object[] args = room == null ? new Object[]{me.getId()} : new Object[]{me.getId(), room};
        return db.query("select * from chat_call_log where owner_id=?" + filter + " order by started_at desc limit 100",
                (r,n)->new Entry(r.getString("call_key"),r.getString("room_key"),r.getBoolean("video"),
                r.getBoolean("outgoing"),r.getString("outcome"),r.getLong("started_at"),
                r.getObject("answered_at",Long.class),r.getObject("ended_at",Long.class),r.getInt("recoveries"),
                r.getInt("device_count"),r.getObject("rtt_ms",Integer.class),r.getObject("loss_percent",Double.class)),args);
    }

    public List<Active> available(Member me,String room) {
        return db.queryForList("select call_key from chat_call_log where owner_id=? and room_key=? and started_at>? order by started_at desc limit 20",
                String.class,me.getId(),room,System.currentTimeMillis()-43_200_000).stream().map(calls::find)
                .flatMap(Optional::stream).filter(c->c.roomId().equals(room) && c.state()==AudioCallState.ACTIVE &&
                        c.participant(me.getEmail()).isPresent())
                .map(c->new Active(c.callId(),c.video(),c.participant(me.getEmail()).orElseThrow().status()==AudioCallParticipantStatus.JOINED,
                        c.joinedParticipants().stream().map(AudioCallParticipant::name).toList())).toList();
    }

    @Scheduled(fixedDelay=15000)
    public void expire() {
        long now=System.currentTimeMillis();
        db.update("update chat_call_log set outcome='MISSED',ended_at=started_at+45000 where outcome='INVITED' and started_at<?",now-45000);
        for(String id:db.queryForList("select distinct call_key from chat_call_log where ended_at is null and last_seen<? limit 500",String.class,now-45000)) {
            if(calls.find(id).isEmpty()) finish(id);
        }
        db.update("delete from chat_call_log where ended_at<?",now-90L*86400000);
        db.update("delete from chat_call_identity where started_at<? and not exists (select 1 from chat_call_log l where l.call_key=chat_call_identity.call_key)",now-90L*86400000);
    }
}

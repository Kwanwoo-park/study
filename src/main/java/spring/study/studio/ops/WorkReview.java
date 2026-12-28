package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class WorkReview {
    private final EntityManager em;
    public record Waiting(String kind,String id,LocalDateTime due,boolean failed,long seconds) {}
    public record Failure(String method,String path,int status,String type,long count,LocalDateTime first,LocalDateTime last) {}
    public record Summary(List<Waiting> waiting,List<Failure> failures,Map<String,Long> checks,Map<String,Long> usage) {}

    public Summary summary() {
        List<Failure> failures = em.createQuery("""
                select i.requestMethod,i.requestPath,i.httpStatus,i.exceptionType,sum(i.occurrenceCount),
                       min(coalesce(i.firstAt,i.occurredAt)),max(i.occurredAt)
                from SystemIncident i where i.acknowledged=false
                group by i.requestMethod,i.requestPath,i.httpStatus,i.exceptionType
                having sum(i.occurrenceCount)>1 order by max(i.occurredAt) desc
                """,Failure.class).setMaxResults(30).getResultList();
        return new Summary(waiting(),failures,checks(),usage());
    }

    public List<Waiting> waiting() {
        LocalDateTime now = ServiceTime.now();
        ArrayList<Waiting> delays = new ArrayList<>();
        List<Object[]> chats = em.createQuery("""
                select s.id,s.sendAt,s.failed from ScheduledChat s where s.failed=true or s.sendAt<=:now order by s.sendAt
                """,Object[].class).setParameter("now",now).setMaxResults(20).getResultList();
        chats.forEach(r->add(delays,"CHAT",r,(boolean)r[2],now));
        List<Object[]> posts = em.unwrap(org.hibernate.Session.class).createNativeQuery("""
                select board_id,release_at from board where publication='SCHEDULED' and release_at<=?1 order by release_at
                """,Object[].class).setParameter(1,now).setMaxResults(20).getResultList();
        posts.forEach(r->add(delays,"POST",r,false,now));
        List<Object[]> alerts = em.createQuery("""
                select t.id,t.remindAt from todo t where t.remindAt<=:now order by t.remindAt
                """,Object[].class).setParameter("now",now).setMaxResults(20).getResultList();
        alerts.forEach(r->add(delays,"TODO",r,false,now));
        List<Object[]> meetings = em.createQuery("""
                select p.id,p.meetingAt from ChatPoll p where p.meetingRemindedAt is null and
                p.meetingAt>:now and p.meetingAt<=:soon order by p.meetingAt
                """,Object[].class).setParameter("now",now).setParameter("soon",now.plusMinutes(30)).setMaxResults(20).getResultList();
        meetings.forEach(r->add(delays,"MEETING",new Object[]{r[0],((LocalDateTime)r[1]).minusMinutes(30)},false,now));
        List<Object[]> responses = em.createQuery("""
                select p.id,p.responseDueAt from ChatPoll p where p.responseDueAt<=:now order by p.responseDueAt
                """,Object[].class).setParameter("now",now).setMaxResults(20).getResultList();
        responses.forEach(r->add(delays,"RSVP",r,false,now));
        List<Object[]> tasks = em.createQuery("""
                select t.id,t.due from RoomTask t where t.done=false and t.due<:today and t.remindedAt is null order by t.due
                """,Object[].class).setParameter("today",now.toLocalDate()).setMaxResults(20).getResultList();
        tasks.forEach(r->add(delays,"TASK",new Object[]{r[0],((LocalDate)r[1]).plusDays(1).atStartOfDay()},false,now));
        delays.sort(Comparator.comparing(Waiting::due));
        return delays;
    }

    private void add(List<Waiting> list,String kind,Object[] row,boolean failed,LocalDateTime now) {
        LocalDateTime due = row[1] instanceof java.sql.Timestamp ts ? ts.toLocalDateTime() : (LocalDateTime)row[1];
        list.add(new Waiting(kind,row[0].toString(),due,failed,Math.max(0,Duration.between(due,now).toSeconds())));
    }

    private long count(String query) {
        return em.createQuery("select count(*) "+query,Long.class).getSingleResult();
    }

    private Map<String,Long> checks() {
        LinkedHashMap<String, Long> result = new LinkedHashMap<>();
        result.put("참여자 수 불일치",count("from room r where r.count<>(select count(*) from ChatRoomMember c where c.room=r)"));
        result.put("방장 없는 그룹",count("""
                from room r where (r.directRoom=false or (r.directRoom is null and r.name not like '%@% %@%'))
                and not exists(select c.member.id from ChatRoomMember c where c.room=r and c.member.id=r.hostId)
                """));
        result.put("1인 이하 개인방",count("""
                from room r where (r.directRoom=true or (r.directRoom is null and r.name like '%@% %@%'))
                and (select count(*) from ChatRoomMember c where c.room=r)<2
                """));
        result.put("중복 개인방 회원 쌍",((Number)em.createNativeQuery("""
                select count(*) from (
                    select a,b from (
                        select min(c.member_id) as a,max(c.member_id) as b from room r join chat_room_member c on c.room_id=r.id
                        where r.direct_room=true or (r.direct_room is null and r.name like '%@% %@%')
                        group by r.id having count(*)=2
                    ) pairs_by_room group by a,b having count(*)>1
                ) duplicates
                """).getSingleResult()).longValue());
        result.put("원본 없는 사진",((Number)em.createNativeQuery("""
                select count(*) from board_img i left join board b on b.board_id=i.board_id where b.board_id is null
                """).getSingleResult()).longValue());
        result.put("만료된 미첨부 채팅 사진",em.createQuery("select count(*) from ChatImageUpload i where i.expiresAt<:now",Long.class)
                .setParameter("now",LocalDateTime.now()).getSingleResult());
        return result;
    }

    private Map<String,Long> usage() {
        LinkedHashMap<String, Long> stats = new LinkedHashMap<>();
        stats.put("공유 중인 메모",em.createQuery("select count(distinct g.memo.id) from MemoGrant g",Long.class).getSingleResult());
        stats.put("편집 허용 공유",count("from MemoGrant g where g.editable=true"));
        stats.put("모임 응답",count("""
                from MeetingAttendance a where exists(select c.member.id from ChatRoomMember c where c.room=a.poll.room and c.member=a.member)
                """));
        stats.put("모임 응답 대상",count("from ChatPoll p,ChatRoomMember c where c.room=p.room and p.meetingAt is not null"));
        stats.put("완료한 그룹 할 일",count("from RoomTask t where t.done=true"));
        stats.put("전체 그룹 할 일",count("from RoomTask"));
        Object[] totals = em.createQuery("""
                select count(*),sum(case when t.done=true and cast(t.completedAt as LocalDate)<=t.due then 1 else 0 end)
                from RoomTask t where t.meetingId is not null and t.due<:today
                """,Object[].class).setParameter("today",ServiceTime.today()).getSingleResult();
        stats.put("기한 지난 회의록 할 일",(Long)totals[0]);
        stats.put("기한 내 완료",totals[1]==null?0:(Long)totals[1]);
        return stats;
    }
}

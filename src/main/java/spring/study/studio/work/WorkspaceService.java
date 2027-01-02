package spring.study.studio.work;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.studio.Marks;
import spring.study.studio.MemberMark;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkspaceService {
    private final EntityManager em;
    private final Marks marks;

    public record Layout(List<Integer> order,List<Integer> hidden) {}
    private static final List<Integer> SECTIONS = List.of(0,1,2,3,4,5,6);
    private static final spring.study.studio.MemberMark.Kind LAYOUT=spring.study.studio.MemberMark.Kind.HOME_LAYOUT;

    public Layout layout(Member owner) {
        MemberMark entry = marks.get(owner,LAYOUT,"home");
        if (entry==null) return new Layout(SECTIONS,List.of());
        List<Integer> items = java.util.Arrays.stream(entry.getLabel().split(",")).map(Integer::valueOf).toList();
        return new Layout(items.stream().map(i->Math.abs(i)-1).toList(),items.stream().filter(i->i<0).map(i->-i-1).toList());
    }

    @Transactional
    public void layout(Member owner,Layout layout) {
        require(layout.order()!=null && layout.hidden()!=null && layout.order().size()==SECTIONS.size()
                && layout.order().containsAll(SECTIONS) && layout.order().containsAll(layout.hidden()),"표시 순서를 확인해 주세요.");
        marks.set(owner,LAYOUT,"home",layout.order().stream().map(i->String.valueOf((i+1)*(layout.hidden().contains(i)?-1:1)))
                .collect(java.util.stream.Collectors.joining(",")));
    }

    public record Activity(long completed, long minutes) {}
    public record Focus(int minutes, long remaining, long today, long week) {}

    public Activity activity(Member owner, YearMonth month) {
        LocalDateTime start = month.atDay(1).atStartOfDay();
        LocalDateTime end = start.plusMonths(1);
        long completed = em.createQuery("""
                select count(t) from todo t where t.member = :owner and t.completedAt >= :start and t.completedAt < :end
                """, Long.class).setParameter("owner", owner).setParameter("start", start).setParameter("end", end).getSingleResult();
        long minutes = em.createQuery("""
                select coalesce(sum(f.minutes), 0) from FocusSession f
                where f.owner = :owner and f.endsAt >= :start and f.endsAt < :end and f.endsAt <= :now
                """, Long.class).setParameter("owner", owner).setParameter("start", start).setParameter("end", end)
                .setParameter("now", ServiceTime.now()).getSingleResult();
        return new Activity(completed, minutes);
    }

    private record Snapshot(int minutes, LocalDateTime lastEnd, long today, long week) {
        Focus at(LocalDateTime now) {
            long remaining = minutes == 0 ? 0 : Duration.between(now, lastEnd).toMillis();
            return new Focus(minutes, remaining, today, week);
        }
    }

    public Focus focus(Member owner) {
        return focus(owner, ServiceTime.now());
    }

    private Focus focus(Member owner, LocalDateTime now) {
        LocalDateTime today = now.toLocalDate().atStartOfDay();
        // The member lock on writes ensures only one session can end in the future.
        return em.createQuery("""
                select coalesce(max(case when f.endsAt > :now then f.minutes else 0 end), 0), max(f.endsAt),
                       coalesce(sum(case when f.endsAt between :today and :now then f.minutes else 0 end), 0L),
                       coalesce(sum(case when f.endsAt <= :now then f.minutes else 0 end), 0L)
                from FocusSession f where f.owner = :owner and f.endsAt >= :weekStart
                """, Snapshot.class).setParameter("owner", owner).setParameter("now", now)
                .setParameter("today", today).setParameter("weekStart", today.minusDays(6)).getSingleResult().at(now);
    }

    @Transactional
    public Focus start(Member owner, int minutes) {
        return start(owner,minutes,null,null,false);
    }

    public record Target(String kind,Long id,String title,String room,long minutes) {}

    public record Breakdown(String kind,String title,long minutes) {}

    public List<Breakdown> week(Member me,int weeksAgo) {
        require(weeksAgo>=0 && weeksAgo<=52,"회고 기간을 확인해 주세요.");
        LocalDateTime now = ServiceTime.now();
        LocalDateTime start = now.toLocalDate().with(java.time.DayOfWeek.MONDAY).minusWeeks(weeksAgo).atStartOfDay();
        return em.createQuery("""
                select f.sourceKind,coalesce(t.content,g.body),sum(f.minutes)
                from FocusSession f
                left join todo t on f.sourceKind='TODO' and f.sourceId=t.id and t.member=:me
                left join RoomTask g on f.sourceKind='TASK' and f.sourceId=g.id and
                  exists(select c.member.id from ChatRoomMember c where c.member=:me and c.room=g.room)
                where f.owner=:me and f.endsAt>=:start and f.endsAt<:end and f.endsAt<=:now
                group by f.sourceKind,f.sourceId,t.content,g.body order by sum(f.minutes) desc
                """,Breakdown.class).setParameter("me",me).setParameter("start",start).setParameter("end",start.plusWeeks(1))
                .setParameter("now",now).getResultList();
    }

    public List<Target> targets(Member me) {
        HashMap<String, Long> totals = new HashMap<>();
        LocalDateTime now = ServiceTime.now();
        LocalDateTime monday = now.toLocalDate().with(java.time.DayOfWeek.MONDAY).atStartOfDay();
        for (Object[] r : em.createQuery("""
                select f.sourceKind,f.sourceId,sum(f.minutes) from FocusSession f where f.owner=:me
                and f.endsAt between :start and :now and f.sourceId is not null group by f.sourceKind,f.sourceId
                """,Object[].class).setParameter("me",me).setParameter("start",monday).setParameter("now",now).getResultList())
            totals.put(r[0]+"-"+r[1],(Long)r[2]);
        ArrayList<Target> result = new ArrayList<>();
        for (Object[] r : em.createQuery("""
                select t.id,t.content,t.completed from todo t where t.member=:me and
                (t.completed=false or exists (select f.id from FocusSession f where f.owner=:me and f.sourceKind='TODO'
                  and f.sourceId=t.id and f.endsAt>=:start)) order by t.completed,t.dueDate asc nulls last,t.id desc
                """,Object[].class).setParameter("me",me).setParameter("start",monday).getResultList())
            result.add(new Target("TODO",(Long)r[0],(String)r[1],null,totals.getOrDefault("TODO-"+r[0],0L)));
        for (Object[] r : em.createQuery("""
                select t.id,t.body,t.room.roomId from RoomTask t where t.assignee=:me and
                exists(select c.room.id from ChatRoomMember c where c.member=:me and c.room=t.room)
                and (t.done=false or t.completedAt>=:start) order by t.done,t.due asc nulls last,t.id desc
                """,Object[].class).setParameter("me",me).setParameter("start",monday).getResultList())
            result.add(new Target("TASK",(Long)r[0],(String)r[1],(String)r[2],totals.getOrDefault("TASK-"+r[0],0L)));
        return result;
    }

    @Transactional
    public Focus start(Member owner, int minutes,String kind,Long id,boolean rooftop) {
        require(minutes >= 5 && minutes <= 90, "5~90분 사이로 설정해 주세요.");
        marks.lock(owner);
        LocalDateTime now = ServiceTime.now();
        Focus previous = focus(owner, now);
        require(previous.minutes() == 0, "이미 진행 중인 타이머가 있습니다.");
        FocusSession session = new FocusSession();
        if (kind!=null || id!=null) {
            require(id!=null && ("TODO".equals(kind) || "TASK".equals(kind)), "할 일을 선택해 주세요.");
            String hql = "TODO".equals(kind) ? "select count(t) from todo t where t.member=:me and t.id=:id" :
                "select count(t) from RoomTask t where t.assignee=:me and t.id=:id and exists(select c.room.id from ChatRoomMember c where c.room=t.room and c.member=:me)";
            require(em.createQuery(hql,Long.class).setParameter("me",owner).setParameter("id",id).getSingleResult()==1,"할 일을 찾을 수 없습니다.");
        }
        session.sourceKind=kind;
        session.sourceId=id;
        session.rooftop=rooftop;
        session.owner = owner;
        session.minutes = minutes;
        session.endsAt = now.plusMinutes(minutes);
        em.persist(session);
        return new Focus(minutes, Duration.ofMinutes(minutes).toMillis(), previous.today(), previous.week());
    }

    @Transactional
    public void cancel(Member owner) {
        marks.lock(owner);
        em.createQuery("delete from FocusSession f where f.owner = :owner and f.endsAt > :now")
                .setParameter("owner", owner).setParameter("now", ServiceTime.now()).executeUpdate();
    }
}

package spring.study.studio.ops;

import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.component.*;
import spring.study.admin.dto.DeploymentInfo;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.*;

@Component
@RequiredArgsConstructor
@Transactional
public class OpsStore {
    private final EntityManager em;
    private final DeploymentMetadata deploy;
    private final ApiMetrics metrics;
    private final ActivitySummary activity;
    public record Event(String label, LocalDateTime at,long amount,long errors,long latency,Long actor,Long peakHeap) {}
    public record Audience(long dau,long wau,long mau,long returning,Map<String,Long> usage) {}

    public void maintenance(String message,long start,long end) {
        OpsEntry event = new OpsEntry("maintenance",message,start);
        event.latency=end;
        em.persist(event);
    }

    public void audit(long id,String label,int status) {
        OpsEntry event = new OpsEntry("audit",label.substring(0,Math.min(240,label.length())),status);
        event.actor=id;
        em.persist(event);
    }

    public List<Member> admins() {
        return em.createQuery("from member where role=:role",Member.class).setParameter("role",Role.ADMIN).getResultList();
    }

    public List<Event> list(String kind,int limit) {
        return em.createQuery("from OpsEntry where kind=:kind order by loggedAt desc,id desc",OpsEntry.class)
                .setParameter("kind",kind).setMaxResults(limit).getResultList().stream()
                .map(e -> new Event("audit".equals(kind) ? AuditHistory.safeLabel(e.label) : e.label,
                        e.loggedAt, e.amount, e.errors, e.latency, e.actor, e.peakHeap)).toList();
    }

    public void flag(String name,boolean enabled) {
        em.createQuery("delete from OpsEntry where kind='flag' and label=:label").setParameter("label",name).executeUpdate();
        em.persist(new OpsEntry("flag",name,enabled?1:0));
    }

    public long capture(Long previous,Long bytes) {
        OpsEntry e=previous==null?null:em.find(OpsEntry.class,previous);
        if(e==null) {
            DeploymentInfo build = deploy.snapshot();
            String name=build.commit().isBlank()?"local":build.commit();
            e=new OpsEntry("build",name+(build.dirty()?" *":""),0);
            e.loggedAt=build.startedAt();
            em.persist(e);
        }
        ApiMetrics.Lifetime all = metrics.lifetime();
        e.amount=all.calls();
        e.latency=all.averageMs();
        Runtime vm = Runtime.getRuntime();
        e.peakHeap=Math.max(e.peakHeap==null?0L:e.peakHeap,vm.totalMemory()-vm.freeMemory());
        e.errors=all.failed();
        LocalDate today = ServiceTime.today();
        if(bytes!=null) {
            em.persist(new OpsEntry("size","DB",bytes));
            em.createQuery("delete from OpsEntry where kind='size' and loggedAt<:start")
                    .setParameter("start",today.minusDays(30).atStartOfDay()).executeUpdate();
        }
        record(today);
        if(ServiceTime.now().getMinute()==0) {
            record(today.minusDays(1));
            em.createQuery("delete from ActiveDay where visited<:from").setParameter("from",today.minusDays(31)).executeUpdate();
        }
        return e.id;
    }

    private Set<Long> members(LocalDate day) {
        return new HashSet<>(em.createQuery("select d.member.id from ActiveDay d where d.visited=:day",Long.class)
                .setParameter("day",day).getResultList());
    }

    private void record(LocalDate day) {
        HashSet<Long> added = new HashSet<>(activity.members(day));
        if(added.isEmpty()) return;
        added.removeAll(members(day));
        if(added.isEmpty()) return;
        for(long id:em.createQuery("select m.id from member m where m.id in :ids",Long.class)
                .setParameter("ids",added).getResultList()) {
            ActiveDay d = new ActiveDay();
            d.member=em.getReference(Member.class,id);
            d.visited=day;
            em.persist(d);
        }
    }

    public Audience audience() {
        LocalDate day = ServiceTime.today();
        Set<Long> current = members(day);
        current.addAll(activity.members(day));
        HashSet<Long> week = new HashSet<>(current);
        HashSet<Long> month = new HashSet<>(current);
        HashSet<Long> yesterday = new HashSet<>();
        for (Object[] row : em.createQuery("""
                select d.visited,d.member.id from ActiveDay d where d.visited>=:start and d.visited<:day
                """,Object[].class).setParameter("start",day.minusDays(29)).setParameter("day",day).getResultList()) {
            LocalDate date = (LocalDate)row[0];
            Long id = (Long)row[1];
            month.add(id);
            if(date.isAfter(day.minusDays(7))) week.add(id);
            if(date.equals(day.minusDays(1))) yesterday.add(id);
        }
        long rate=yesterday.isEmpty()?0:Math.round(100.0*current.stream().filter(yesterday::contains).count()/yesterday.size());
        Map<String, Long> usage = activity.snapshot().stream().filter(d->d.date().equals(day))
                .findFirst().map(ActivitySummary.Day::usage).orElse(Map.of());
        return new Audience(current.size(),week.size(),month.size(),rate,usage);
    }
}

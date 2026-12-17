package spring.study.studio.work;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.organizer.CalendarService;
import spring.study.organizer.CalendarService.Entry;
import spring.study.studio.Marks;
import java.time.*;
import java.util.*;
import static spring.study.studio.Checks.*;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class Workspace {
    private final EntityManager em;
    private final CalendarService calendar;
    private final Marks marks;

    public record Review(String month,List<Entry> entries,long completed,long posts,long diaries,long minutes) {}
    public record Focus(int minutes,long remaining,long today,long week) {}

    @GetMapping("/month")
    public Review relative(@AuthenticationPrincipal Member me,@RequestParam(defaultValue="0") int offset) {
        require(Math.abs((long)offset)<1200,"조회할 달을 확인해 주세요.");
        return month(me,YearMonth.from(ServiceTime.today()).plusMonths(offset));
    }

    @GetMapping("/month/{month}")
    public Review month(@AuthenticationPrincipal Member me,@PathVariable YearMonth month) {
        var start = month.atDay(1);
        var end = start.plusMonths(1);
        var entries = calendar.month(me,month);
        long posts = entries.stream().filter(e->"게시글".equals(e.kind())).count();
        var completed = em.createQuery("select count(t) from todo t where t.member=:me and t.completedAt>=:start and t.completedAt<:end",Long.class)
                .setParameter("me",me).setParameter("start",start.atStartOfDay()).setParameter("end",end.atStartOfDay()).getSingleResult();
        return new Review(month.toString(),entries,completed,posts,entries.stream().filter(e->"일기".equals(e.kind())).count(),minutes(me,start,end));
    }

    private long minutes(Member me,LocalDate start,LocalDate end) {
        return em.createQuery("""
                select coalesce(sum(f.minutes),0) from FocusSession f where f.owner=:me and f.endsAt>=:start
                and f.endsAt<:end and f.endsAt<=:now
                """,Long.class).setParameter("me",me).setParameter("start",start.atStartOfDay())
                .setParameter("end",end.atStartOfDay()).setParameter("now",ServiceTime.now()).getSingleResult();
    }

    private FocusSession active(Member me) {
        return em.createQuery("from FocusSession f where f.owner=:me and f.endsAt>:now",FocusSession.class)
                .setParameter("me",me).setParameter("now",ServiceTime.now()).getResultList().stream().findFirst().orElse(null);
    }

    @GetMapping("/focus")
    public Focus focus(@AuthenticationPrincipal Member me) {
        var f=active(me);
        var today=ServiceTime.today();
        return new Focus(f==null?0:f.minutes,f==null?0:Math.max(0,Duration.between(ServiceTime.now(),f.endsAt).toMillis()),
                minutes(me,today,today.plusDays(1)),minutes(me,today.minusDays(6),today.plusDays(1)));
    }

    @PostMapping("/focus") @Transactional
    public Focus start(@AuthenticationPrincipal Member me,@RequestParam int minutes) {
        marks.lock(me);
        require(minutes>=5 && minutes<=90,"5~90분 사이로 설정해 주세요.");
        require(active(me)==null,"이미 진행 중인 타이머가 있습니다.");
        var f=new FocusSession();
        f.owner=me;
        f.minutes=minutes;
        f.endsAt=ServiceTime.now().plusMinutes(minutes);
        em.persist(f);
        return focus(me);
    }

    @DeleteMapping("/focus") @Transactional
    public void cancel(@AuthenticationPrincipal Member me) {
        marks.lock(me);
        var f=active(me);
        if(f!=null) em.remove(f);
    }
}

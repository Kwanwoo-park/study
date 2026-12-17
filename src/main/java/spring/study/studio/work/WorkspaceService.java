package spring.study.studio.work;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.organizer.CalendarService;
import spring.study.organizer.CalendarService.Entry;
import spring.study.studio.Marks;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;

import static spring.study.studio.Checks.require;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkspaceService {
    private final EntityManager em;
    private final CalendarService calendar;
    private final Marks marks;

    public record Review(String month, List<Entry> entries, long completed, long posts, long diaries, long minutes) {}
    public record Focus(int minutes, long remaining, long today, long week) {}

    public Review month(Member owner, YearMonth month) {
        var start = month.atDay(1).atStartOfDay();
        var end = start.plusMonths(1);
        var entries = calendar.month(owner, month);
        long posts = entries.stream().filter(e -> "게시글".equals(e.kind())).count();
        long diaries = entries.stream().filter(e -> "일기".equals(e.kind())).count();
        long completed = em.createQuery("""
                select count(t) from todo t where t.member = :owner and t.completedAt >= :start and t.completedAt < :end
                """, Long.class).setParameter("owner", owner).setParameter("start", start).setParameter("end", end).getSingleResult();
        long minutes = em.createQuery("""
                select coalesce(sum(f.minutes), 0) from FocusSession f
                where f.owner = :owner and f.endsAt >= :start and f.endsAt < :end and f.endsAt <= :now
                """, Long.class).setParameter("owner", owner).setParameter("start", start).setParameter("end", end)
                .setParameter("now", ServiceTime.now()).getSingleResult();
        return new Review(month.toString(), entries, completed, posts, diaries, minutes);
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
        var today = now.toLocalDate().atStartOfDay();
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
        require(minutes >= 5 && minutes <= 90, "5~90분 사이로 설정해 주세요.");
        marks.lock(owner);
        var now = ServiceTime.now();
        var previous = focus(owner, now);
        require(previous.minutes() == 0, "이미 진행 중인 타이머가 있습니다.");
        var session = new FocusSession();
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

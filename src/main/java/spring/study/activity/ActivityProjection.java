package spring.study.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.dto.MemberDeletedEvent;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.time.Duration;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ActivityProjection {
    private final EntityManager em;
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final PostIndex index;
    private final ActivityQueries queries;
    private final MemberService members;
    private final NotificationService notifications;

    @Transactional
    public boolean accept(Activity event, long offset, boolean replay) {
        long now = System.currentTimeMillis();
        if (event.occurredAt() > now + 60_000) throw new IllegalArgumentException("Activity is in the future");
        if (event.occurredAt() < now - Duration.ofDays(90).toMillis()) return false;
        if (em.find(Member.class, event.actor()) == null) return false;
        if ((event.kind() == Activity.Kind.TRANSFER || event.kind() == Activity.Kind.REVERSE)
                && (event.related() == null || em.find(Member.class, event.related()) == null)) return false;
        boolean fresh = em.find(ActivityRow.class, event.eventId()) == null;
        if (!fresh && !replay) return false;
        boolean check = fresh && !replay && (event.kind() == Activity.Kind.REPORT || event.kind() == Activity.Kind.TRANSFER)
                && event.occurredAt() >= now - ActivityQueries.HOUR;
        List<ActivityQueries.Alert> previous = check ? queries.alerts(now) : List.<ActivityQueries.Alert>of();
        if (fresh) em.persist(new ActivityRow(event, offset));
        switch (event.kind()) {
            case BOARD, EDIT -> {
                if (!replay) index.refresh(Long.parseLong(event.subject()));
            }
            case REPORT, TRANSFER -> {
                if (check) {
                    em.flush();
                    for (ActivityQueries.Alert alert : queries.alerts(now)) {
                        if (alert.triggeredBy(event) && previous.stream().noneMatch(alert::sameSignal)) {
                            members.findAdministrators().forEach(admin -> notifications.createNotification(admin,
                                    alert.label() + " · " + alert.total() + "건", Group.ADMIN, alert.link()));
                        }
                    }
                }
            }
            default -> { }
        }
        publisher.publishEvent(new ActivitySignals.Projected(event));
        return fresh;
    }

    @EventListener
    @Transactional
    public void remove(MemberDeletedEvent deleted) {
        em.createQuery("""
                delete from ActivityRow a where a.actor=:id
                  or (a.kind in ('TRANSFER','REVERSE') and a.related=:id)
                """).setParameter("id", deleted.memberId()).executeUpdate();
    }

    @Transactional
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 25 4 * * *")
    public void cleanup() {
        em.createQuery("delete from ActivityRow a where a.occurredAt<:old")
                .setParameter("old", System.currentTimeMillis() - Duration.ofDays(90).toMillis()).executeUpdate();
    }
}

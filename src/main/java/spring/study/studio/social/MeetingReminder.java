package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.common.time.ServiceTime;
import spring.study.studio.ops.OpsControls;

@Component
@RequiredArgsConstructor
@Slf4j
public class MeetingReminder {
    private final EntityManager em;
    private final Meetings meetings;
    private final OpsControls controls;

    @Scheduled(fixedDelay = 60000, initialDelay = 30000)
    public void check() {
        if (!controls.flags().getOrDefault("groups", true)) return;
        var now = ServiceTime.now();
        var ids = em.createQuery("""
                select p.id from ChatPoll p where p.meetingRemindedAt is null
                and p.meetingAt > :now and p.meetingAt <= :soon order by p.meetingAt
                """, Long.class).setParameter("now", now).setParameter("soon", now.plusMinutes(30)).setMaxResults(50).getResultList();
        for (long id : ids) {
            try { meetings.remind(id); }
            catch (RuntimeException e) { log.warn("Meeting reminder {} failed: {}", id, e.getClass().getSimpleName()); }
        }
    }
}

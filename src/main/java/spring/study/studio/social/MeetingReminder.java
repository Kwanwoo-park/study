package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.common.time.ServiceTime;
import spring.study.studio.facade.CollaborationFacade;
import spring.study.studio.ops.OpsControls;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class MeetingReminder {
    private final EntityManager em;
    private final CollaborationFacade collaboration;
    private final OpsControls controls;

    @Scheduled(fixedDelay = 60000, initialDelay = 30000)
    public void check() {
        if (!controls.flags().getOrDefault("groups", true)) return;
        LocalDateTime now = ServiceTime.now();
        List<Long> ids = em.createQuery("""
                select p.id from ChatPoll p where p.meetingRemindedAt is null
                and p.meetingAt > :now and p.meetingAt <= :soon order by p.meetingAt
                """, Long.class).setParameter("now", now).setParameter("soon", now.plusMinutes(30)).setMaxResults(50).getResultList();
        spring.study.studio.ops.BatchRun.process(ids,collaboration::remindMeeting);
        List<Long> replies = em.createQuery(
                "select p.id from ChatPoll p where p.responseDueAt<=:now order by p.responseDueAt",Long.class)
                .setParameter("now",now).setMaxResults(50).getResultList();
        spring.study.studio.ops.BatchRun.process(replies,collaboration::requestReplies);
    }

    @Scheduled(fixedDelay=300000,initialDelay=45000)
    public void overdue() {
        if (!controls.flags().getOrDefault("groups",true)) return;
        List<Long> ids = em.createQuery("""
                select t.id from RoomTask t where t.done=false and t.due<:today and t.remindedAt is null
                order by t.due,t.id
                """,Long.class).setParameter("today",ServiceTime.today()).setMaxResults(100).getResultList();
        spring.study.studio.ops.BatchRun.process(ids,collaboration::remindTask);
    }
}

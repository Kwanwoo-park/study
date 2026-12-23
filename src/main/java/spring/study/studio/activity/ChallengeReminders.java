package spring.study.studio.activity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
public class ChallengeReminders {
    private final EntityManager em;
    private final NotificationService notifications;

    @Transactional
    @Scheduled(fixedDelay = 60000, initialDelay = 45000)
    public void send() {
        var now = ServiceTime.now();
        var today = now.toLocalDate();
        var participants = em.createQuery("""
                select p from ChallengeParticipant p join fetch p.challenge c
                where p.active=true and p.remindTime<=:time and (p.remindedOn is null or p.remindedOn<:day)
                and c.closed=false and :day between c.starts and c.ends
                and (c.weekdays is null or locate(:weekday,c.weekdays)>0)
                and (c.room is null or exists (select m.member.id from ChatRoomMember m where m.room=c.room and m.member=p.member))
                and not exists (select x.id from ChallengeCheck x where x.participant=p and x.checkedOn=:day)
                order by p.remindTime,p.id
                """,ChallengeParticipant.class).setParameter("time",now.toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString())
                .setParameter("day",today).setParameter("weekday",Integer.toString(today.getDayOfWeek().getValue()))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).setMaxResults(100).getResultList();
        for (var p : participants) {
            p.remindedOn = today;
            if (!p.member.isAccessBlocked() && !p.member.quietAt(now.toLocalTime()))
                notifications.createUngrouped(p.member, "오늘의 챌린지를 인증해 주세요. " + p.challenge.title,
                        Group.ADMIN, "/studio#challenges/" + p.challenge.code);
        }
    }
}

package spring.study.organizer.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.PersonalOrganizer;

@Service
@RequiredArgsConstructor
public class ReminderApiFacade {
    private final PersonalOrganizer personal;
    private final NotificationService notifications;

    @Transactional
    public void respond(Member owner, long id, String action) {
        Notification alert = notifications.lockUnread(owner, id, Group.ADMIN);
        if (!"/todo".equals(alert.getUrl()) || alert.getTargetId() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "내 항목을 찾을 수 없습니다.");
        }
        personal.applyReminder(owner, Long.parseLong(alert.getTargetId()), action);
        notifications.updateRead(alert);
    }
}

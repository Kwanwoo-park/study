package spring.study.organizer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatSendFacade;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.todo.entity.Todo;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrganizerJobs {
    private final TransactionRunner transactions;
    private final EntityManager em;
    private final ChatSendFacade chat;
    private final NotificationService alerts;

    @Scheduled(fixedDelay = 3600000)
    public void purge() {
        transactions.write(() -> em.createQuery("delete from TrashedMemo t where t.expiresAt<=:now")
                .setParameter("now", ServiceTime.now()).executeUpdate());
    }

    @Scheduled(fixedDelay = 15000)
    public void dispatch() {
        var now = ServiceTime.now();
        var ids = em.createQuery("select s.id from ScheduledChat s where s.failed=false and s.sendAt<=:now order by s.sendAt", String.class)
                .setParameter("now", now).setMaxResults(50).getResultList();
        for (var id : ids) {
            try {
                transactions.write(() -> {
                    var task = em.find(ScheduledChat.class, id, LockModeType.PESSIMISTIC_WRITE);
                    if (task == null || task.isFailed() || task.getSendAt().isAfter(now)) return null;
                    var result = chat.messageSend(ChatMessageRequestDto.builder().email(task.getOwner().getEmail())
                            .roomId(task.getRoom()).id(id).type(MessageType.TALK).message(task.getBody()).build());
                    if (result.getStatusCode().is2xxSuccessful()) em.remove(task);
                    else if (result.getStatusCode().is5xxServerError()) task.retry(now);
                    else task.fail();
                    return null;
                });
            } catch (RuntimeException failure) {
                log.warn("예약 메시지 재시도 {}", id);
                transactions.write(() -> {
                    var task = em.find(ScheduledChat.class, id, LockModeType.PESSIMISTIC_WRITE);
                    if (task != null && !task.getSendAt().isAfter(now)) task.retry(now);
                    return null;
                });
            }
        }
    }

    @Scheduled(fixedDelay = 30000)
    public void reminders() {
        var now = ServiceTime.now();
        var ids = em.createQuery("select t.id from todo t where t.remindAt<=:now order by t.remindAt", Long.class)
                .setParameter("now", now).setMaxResults(100).getResultList();
        for (var id : ids) {
            try {
                transactions.write(() -> {
                    var todo = em.find(Todo.class, id, LockModeType.PESSIMISTIC_WRITE);
                    if (todo == null || todo.getRemindAt() == null || todo.getRemindAt().isAfter(now)) return null;
                    todo.remindAt(null);
                    if (!todo.isCompleted()) {
                        var content = todo.getContent();
                        var preview = content.substring(0, content.offsetByCodePoints(0, Math.min(100, content.codePointCount(0, content.length()))));
                        alerts.createUngrouped(todo.getMember(), "다시 알림 · " + preview, Group.ADMIN, "/todo").setTargetId(id.toString());
                    }
                    return null;
                });
            } catch (RuntimeException failure) {
                log.warn("할 일 다시 알림 보류 {}", id);
            }
        }
    }
}

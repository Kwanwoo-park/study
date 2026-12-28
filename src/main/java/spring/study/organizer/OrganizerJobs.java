package spring.study.organizer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.todo.entity.Todo;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrganizerJobs {
    private final TransactionRunner transactions;
    private final EntityManager em;
    private final ChatSendApiFacade chat;
    private final NotificationService alerts;

    @Scheduled(fixedDelay = 3600000)
    public void purge() {
        transactions.write(() -> em.createQuery("delete from TrashedMemo t where t.expiresAt<=:now")
                .setParameter("now", ServiceTime.now()).executeUpdate());
    }

    @Scheduled(fixedDelay = 15000)
    public void dispatch() {
        LocalDateTime now = ServiceTime.now();
        List<String> ids = em.createQuery(
                "select s.id from ScheduledChat s where s.failed=false and s.sendAt<=:now order by s.sendAt", String.class)
                .setParameter("now", now).setMaxResults(50).getResultList();
        spring.study.studio.ops.BatchRun.process(ids,id->send(id,false));
    }

    public void send(String id,boolean manual) {
        LocalDateTime now = ServiceTime.now();
        boolean success;
        try {
            success=transactions.write(()->{
                ScheduledChat task = em.find(ScheduledChat.class,id,LockModeType.PESSIMISTIC_WRITE);
                if(task==null || (task.isFailed() && !manual) || task.getSendAt().isAfter(now)) return true;
                ResponseEntity<?> result = chat.messageSend(ChatMessageRequestDto.builder().email(task.getOwner().getEmail())
                        .roomId(task.getRoom()).id(id).type(MessageType.TALK).message(task.getBody()).build());
                if(result.getStatusCode().is2xxSuccessful()) { em.remove(task);return true; }
                if(result.getStatusCode().is5xxServerError()) task.retry(now);
                else task.fail();
                return false;
            });
        } catch(RuntimeException failure) {
            transactions.write(()->{
                ScheduledChat task = em.find(ScheduledChat.class,id,LockModeType.PESSIMISTIC_WRITE);
                if (task!=null && !task.getSendAt().isAfter(now)) task.retry(now);
                return null;
            });
            throw failure;
        }
        if(!success) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,"메시지를 보낼 수 없습니다. 참여 상태와 전송 조건을 확인해 주세요.");
    }

    @Scheduled(fixedDelay = 30000)
    public void reminders() {
        LocalDateTime now = ServiceTime.now();
        List<Long> ids = em.createQuery("select t.id from todo t where t.remindAt<=:now order by t.remindAt", Long.class)
                .setParameter("now", now).setMaxResults(100).getResultList();
        spring.study.studio.ops.BatchRun.process(ids,this::remind);
    }

    public void remind(long id) {
        LocalDateTime now = ServiceTime.now();
        transactions.write(() -> {
            Todo todo = em.find(Todo.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (todo == null || todo.getRemindAt() == null || todo.getRemindAt().isAfter(now)) return null;
            todo.remindAt(null);
            if (!todo.isCompleted()) {
                String content = todo.getContent();
                String preview = content.substring(0,
                        content.offsetByCodePoints(0, Math.min(100, content.codePointCount(0, content.length()))));
                alerts.createUngrouped(todo.getMember(), "다시 알림 · " + preview, Group.ADMIN, "/todo").setTargetId(Long.toString(id));
            }
            return null;
        });
    }
}

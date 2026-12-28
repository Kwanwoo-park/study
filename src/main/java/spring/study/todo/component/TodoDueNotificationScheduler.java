package spring.study.todo.component;

import spring.study.common.time.ServiceTime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.common.component.TransactionRunner;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;
import spring.study.todo.entity.Todo;
import spring.study.todo.entity.TodoSeries;
import spring.study.todo.repository.TodoRepository;
import spring.study.todo.service.TodoSeriesService;
import spring.study.todo.service.TodoService;

import java.time.LocalDate;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class TodoDueNotificationScheduler {
    private static final PageRequest BATCH = PageRequest.of(0, 100);
    private static final int PREVIEW_LENGTH = 100;

    private final TodoRepository todoRepository;
    private final NotificationService notificationService;
    private final TodoSeriesService seriesService;
    private final TodoService todos;
    private final TransactionRunner transactionRunner;

    @Scheduled(fixedDelay = 60_000)
    public void sendDueNotifications() {
        sendDueNotifications(ServiceTime.today());
    }

    void sendDueNotifications(LocalDate date) {
        generateOccurrences(date);
        long afterId = 0;
        List<Long> ids;
        do {
            ids = todoRepository.findDueNotificationIds(date, afterId, BATCH);
            for (Long id : ids) {
                queueDueNotification(id, date);
                afterId = id;
            }
        } while (ids.size() == BATCH.getPageSize());
    }

    private void generateOccurrences(LocalDate date) {
        long afterId = 0;
        List<Long> ids;
        do {
            ids = seriesService.dueIds(date, afterId, BATCH);
            for (long id : ids) {
                generateSeries(id, date);
                afterId = id;
            }
        } while (ids.size() == BATCH.getPageSize());
    }

    private void generateSeries(long id, LocalDate through) {
        try {
            transactionRunner.write(() -> {
                seriesService.lock(id).ifPresent(series -> catchUp(series, through));
                return null;
            });
        } catch (RuntimeException exception) {
            log.warn("반복 할 일 생성 실패 (seriesId={})", id, exception);
        }
    }

    private void catchUp(TodoSeries series, LocalDate through) {
        for (int count = 0; count < BATCH.getPageSize(); count++) {
            LocalDate due = series.getNextDue();
            if (due == null || due.isAfter(through)) return;
            todos.createOccurrence(series, due);
            series.advance();
        }
    }

    private void queueDueNotification(Long id, LocalDate date) {
        try {
            transactionRunner.write(() -> {
                if (todoRepository.markDueDateNotified(id, date) == 0) return null;

                Todo todo = todoRepository.findById(id).orElseThrow();
                Notification reminder = notificationService.createUngrouped(todo.getMember(),
                        reminderMessage(todo), Group.ADMIN, "/todo");
                reminder.setTargetId(todo.getId().toString());
                return reminder;
            });
        } catch (RuntimeException exception) {
            log.warn("할 일 마감 알림 저장 실패 (todoId={})", id, exception);
        }
    }

    private String reminderMessage(Todo todo) {
        String content = todo.getContent();
        if (content.codePointCount(0, content.length()) > PREVIEW_LENGTH) {
            content = content.substring(0, content.offsetByCodePoints(0, PREVIEW_LENGTH)) + "…";
        }
        return "오늘 마감인 할 일 · " + content;
    }
}

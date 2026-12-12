package spring.study.notification.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.common.service.EmitterService;
import spring.study.notification.dto.NotificationReadState;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationReadStateCoordinator {
    private final EmitterService emitterService;
    private final NotificationRealtimePublisher publisher;
    private final Map<String, NotificationReadState> pending = new ConcurrentHashMap<>();

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void afterCommit(NotificationReadState read) {
        emitterService.applyReadState(read);
        pending.merge(read.scopeKey(), read, NotificationReadStateCoordinator::latest);
        publishPending(read.scopeKey());
    }

    public void retryPending() {
        emitterService.cleanupEventCache();
        pending.values().removeIf(read -> read.readBefore().isBefore(LocalDateTime.now().minusHours(1)));
        pending.keySet().stream().limit(100).toList().forEach(this::publishPending);
    }

    private void publishPending(String key) {
        NotificationReadState read = pending.get(key);

        if (read == null)
            return;

        try {
            publisher.publishReadState(read);
            pending.remove(key, read);
        } catch (RuntimeException exception) {
            log.warn("Notification read propagation will be retried. memberId={}, notificationId={}", read.memberId(), read.notificationId(), exception);
        }
    }

    private static NotificationReadState latest(NotificationReadState left, NotificationReadState right) {
        return right.readBefore().isAfter(left.readBefore()) ? right : left;
    }
}

package spring.study.kafka.component;

import spring.study.kafka.dto.KafkaDispatchResult;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "spring.study.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaOutboxDispatchCoordinator {
    private final KafkaOutboxDispatcher dispatcher;
    private final TaskScheduler taskScheduler;
    private final Duration initialSafetyDelay;
    private final Duration maxSafetyDelay;
    private final AtomicBoolean immediateRequested = new AtomicBoolean();
    private final AtomicBoolean immediateScheduled = new AtomicBoolean();
    private final Object scheduleMonitor = new Object();
    private volatile Duration nextIdlePollDelay;
    private volatile Instant blockedUntil = Instant.MIN;
    private ScheduledFuture<?> safetyFuture;
    private ScheduledFuture<?> retryFuture;
    private Instant retryScheduledAt;

    public KafkaOutboxDispatchCoordinator(KafkaOutboxDispatcher dispatcher, @Qualifier("kafkaOutboxTaskScheduler") TaskScheduler taskScheduler, @Value("${kafka.outbox.safety-poll-initial-ms:30000}") long initialSafetyDelayMs, @Value("${kafka.outbox.safety-poll-max-ms:300000}") long maxSafetyDelayMs) {
        this.dispatcher = dispatcher;
        this.taskScheduler = taskScheduler;
        this.initialSafetyDelay = Duration.ofMillis(Math.max(initialSafetyDelayMs, 1000L));
        this.maxSafetyDelay = Duration.ofMillis(Math.max(maxSafetyDelayMs, this.initialSafetyDelay.toMillis()));
        this.nextIdlePollDelay = this.initialSafetyDelay;
    }

    @PostConstruct
    public void start() {
        scheduleSafetyPoll(Duration.ZERO);
    }

    @PreDestroy
    public void stop() {
        synchronized (scheduleMonitor) {
            if (safetyFuture != null)
                safetyFuture.cancel(false);

            if (retryFuture != null)
                retryFuture.cancel(false);
        }
    }

    public void requestDispatch() {
        immediateRequested.set(true);
        scheduleDispatchIfIdle();
    }

    private void scheduleDispatchIfIdle() {
        Instant now = Instant.now();

        if (now.isBefore(blockedUntil)) {
            scheduleRetry(blockedUntil);
            return;
        }

        if (!immediateScheduled.compareAndSet(false, true))
            return;

        taskScheduler.schedule(this::runImmediateDispatch, now);
    }

    private void runImmediateDispatch() {
        try {
            do {
                immediateRequested.set(false);

                KafkaDispatchResult result = dispatcher.publishPendingEvents();

                handleDispatchResult(result);

                if (result.failed() && result.retryAt() != null)
                    break;

                if (result.batchFull() || (result.failed() && result.retryAt() == null))
                    immediateRequested.set(true);
            } while (immediateRequested.get());
        } finally {
            immediateScheduled.set(false);

            if (immediateRequested.get())
                scheduleDispatchIfIdle();
        }
    }

    private void runSafetyPoll() {
        synchronized (scheduleMonitor) {
            safetyFuture = null;
        }

        boolean hasWork = false;

        if (Instant.now().isBefore(blockedUntil)) {
            scheduleRetry(blockedUntil);
        } else {
            KafkaDispatchResult result = dispatcher.publishPendingEvents();

            hasWork = result.hasWork();

            handleDispatchResult(result);

            if (result.batchFull() || (result.failed() && result.retryAt() == null))
                requestDispatch();
        }

        Duration nextDelay = hasWork ? initialSafetyDelay : nextIdlePollDelay;
        nextIdlePollDelay = hasWork ? initialSafetyDelay : doubleDelay(nextIdlePollDelay);

        scheduleSafetyPoll(nextDelay);
    }

    private void handleDispatchResult(KafkaDispatchResult result) {
        if (!result.failed()) {
            blockedUntil = Instant.MIN;

            return;
        }

        if (result.retryAt() == null) {
            blockedUntil = Instant.MIN;

            return;
        }

        Duration retryDelay = Duration.between(LocalDateTime.now(), result.retryAt());

        blockedUntil = Instant.now().plus(retryDelay.isNegative() ? Duration.ZERO : retryDelay);

        scheduleRetry(blockedUntil);
    }

    private void scheduleSafetyPoll(Duration delay) {
        synchronized (scheduleMonitor) {
            if (safetyFuture != null && !safetyFuture.isDone())
                return;

            safetyFuture = taskScheduler.schedule(this::runSafetyPoll, Instant.now().plus(delay));
        }
    }

    private void scheduleRetry(Instant retryAt) {
        synchronized (scheduleMonitor) {
            if (retryFuture != null && !retryFuture.isDone() && retryScheduledAt != null && !retryAt.isBefore(retryScheduledAt))
                return;

            if (retryFuture != null)
                retryFuture.cancel(false);

            retryScheduledAt = retryAt;
            retryFuture = taskScheduler.schedule(this::runRetry, retryAt);
        }
    }

    private void runRetry() {
        synchronized (scheduleMonitor) {
            retryFuture = null;
            retryScheduledAt = null;
        }

        requestDispatch();
    }

    private Duration doubleDelay(Duration delay) {
        long doubledMillis = Math.min(delay.toMillis() * 2L, maxSafetyDelay.toMillis());

        return Duration.ofMillis(doubledMillis);
    }
}

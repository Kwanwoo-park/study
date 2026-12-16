package spring.study.kafka.component;

import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import spring.study.kafka.dto.KafkaDispatchResult;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.ScheduledFuture;

@Slf4j
@Component
@ConditionalOnProperty(name = "spring.study.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaOutboxDispatchCoordinator {
    private final KafkaOutboxDispatcher dispatcher;
    private final TaskScheduler taskScheduler;
    private final Duration initialSafetyDelay;
    private final Duration maxSafetyDelay;
    private final Clock clock;

    // One timer for immediate dispatch, retries and the idle safety poll. Only state
    // transitions use the monitor: commits can request delivery while Kafka is slow.
    private ScheduledFuture<?> timer;
    private Instant scheduledAt;
    private Instant blockedUntil = Instant.MIN;
    private Duration idleDelay;
    private long generation;
    private boolean running;
    private boolean requested;
    private boolean stopped;

    public KafkaOutboxDispatchCoordinator(KafkaOutboxDispatcher dispatcher, @Qualifier("kafkaOutboxTaskScheduler") TaskScheduler taskScheduler, @Value("${kafka.outbox.safety-poll-initial-ms:30000}") long initialSafetyDelayMs, @Value("${kafka.outbox.safety-poll-max-ms:300000}") long maxSafetyDelayMs) {
        this.dispatcher = dispatcher;
        this.taskScheduler = taskScheduler;
        this.initialSafetyDelay = Duration.ofMillis(Math.max(initialSafetyDelayMs, 1000L));
        this.maxSafetyDelay = Duration.ofMillis(Math.max(maxSafetyDelayMs, this.initialSafetyDelay.toMillis()));
        this.clock = taskScheduler.getClock();
        this.idleDelay = initialSafetyDelay;
    }

    @PostConstruct
    public void start() {
        requestDispatch();
    }

    @PreDestroy
    public synchronized void stop() {
        stopped = true;
        if (timer != null) timer.cancel(false);
    }

    public synchronized void requestDispatch() {
        if (stopped) return;
        if (running) requested = true;
        else schedule(clock.instant());
    }

    private void schedule(Instant target) {
        Instant at = target.isBefore(blockedUntil) ? blockedUntil : target;
        if (timer != null) {
            if (!at.isBefore(scheduledAt)) return;
            timer.cancel(false);
        }
        long ticket = ++generation;
        scheduledAt = at;
        timer = taskScheduler.schedule(() -> dispatch(ticket), at);
    }

    private void dispatch(long ticket) {
        synchronized (this) {
            if (stopped || ticket != generation) return;
            timer = null;
            running = true;
        }
        KafkaDispatchResult result;
        try {
            result = dispatcher.publishPendingEvents();
        } catch (RuntimeException failure) {
            log.warn("Outbox dispatch interrupted; scheduling recovery", failure);
            result = KafkaDispatchResult.failed(0, LocalDateTime.now(clock).plus(initialSafetyDelay));
        }
        reschedule(result);
    }

    private synchronized void reschedule(KafkaDispatchResult result) {
        running = false;
        if (stopped) return;

        Instant now = clock.instant();
        Instant retry = result.retryAt() == null ? null : result.retryAt().atZone(clock.getZone()).toInstant();
        blockedUntil = result.failed() && retry != null ? retry : Instant.MIN;
        boolean idle = result.next() == KafkaDispatchResult.Next.WAIT && !requested;
        requested = false;
        if (!idle) {
            idleDelay = initialSafetyDelay;
            schedule(now);
            return;
        }

        Instant safety = now.plus(idleDelay);
        idleDelay = Duration.ofMillis(Math.min(idleDelay.toMillis() * 2, maxSafetyDelay.toMillis()));
        schedule(retry != null && retry.isBefore(safety) ? retry : safety);
    }
}

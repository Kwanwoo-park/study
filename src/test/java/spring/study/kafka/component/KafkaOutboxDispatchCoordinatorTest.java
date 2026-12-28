package spring.study.kafka.component;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;
import spring.study.kafka.dto.KafkaDispatchResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class KafkaOutboxDispatchCoordinatorTest {
    private final Instant now = Instant.parse("2026-12-17T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final KafkaOutboxDispatcher dispatcher = mock(KafkaOutboxDispatcher.class);
    private final List<Wakeup> scheduled = new ArrayList<>();
    private KafkaOutboxDispatchCoordinator coordinator;

    private record Wakeup(Runnable task, Instant at) {}

    @BeforeEach
    void start() {
        TaskScheduler scheduler = mock(TaskScheduler.class);
        when(scheduler.getClock()).thenReturn(clock);
        when(scheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            scheduled.add(new Wakeup(call.getArgument(0), call.getArgument(1)));
            return mock(ScheduledFuture.class);
        });
        coordinator = new KafkaOutboxDispatchCoordinator(dispatcher, scheduler, 30000, 300000);
        coordinator.start();
    }

    @Test
    void newWorkPreemptsLocalRetriesButNotBrokerCooldown() {
        LocalDateTime retry = LocalDateTime.now(clock).plusSeconds(5);
        when(dispatcher.publishPendingEvents()).thenReturn(KafkaDispatchResult.waiting(retry), KafkaDispatchResult.failed(0, retry));
        scheduled.get(0).task().run();
        coordinator.requestDispatch();
        scheduled.get(1).task().run(); // An already cancelled task races the replacement.
        verify(dispatcher).publishPendingEvents();
        scheduled.get(2).task().run();
        coordinator.requestDispatch();
        assertThat(scheduled).extracting(Wakeup::at).containsExactly(now, now.plusSeconds(5), now, now.plusSeconds(5));
    }

    @Test
    void coalescesRequestsDuringDispatchAndRecoversFromDatabaseErrors() {
        when(dispatcher.publishPendingEvents()).thenAnswer(call -> {
            coordinator.requestDispatch();
            coordinator.requestDispatch();
            return KafkaDispatchResult.waiting(null);
        }).thenThrow(new IllegalStateException("DB down"));
        scheduled.get(0).task().run();
        scheduled.get(1).task().run();
        coordinator.requestDispatch();
        assertThat(scheduled).extracting(Wakeup::at).containsExactly(now, now, now.plusSeconds(30));
        coordinator.stop();
        scheduled.get(2).task().run();
        verify(dispatcher, times(2)).publishPendingEvents();
    }
}

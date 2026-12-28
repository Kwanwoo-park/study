package spring.study.kafka.component;

import spring.study.common.trace.TraceFlow;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.kafka.core.KafkaTemplate;
import org.apache.kafka.clients.producer.ProducerRecord;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.notification.service.NotificationService;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.kafka.dto.KafkaDispatchResult;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Optional;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KafkaOutboxDispatcherTest {
    private final KafkaOutboxEventRepository repository = mock(KafkaOutboxEventRepository.class);
    private final KafkaTemplate<String, Object> kafka = mock();
    private final IntegrationEventLogService logs = mock(IntegrationEventLogService.class);
    private final KafkaOutboxEventService outbox = new KafkaOutboxEventService(repository, mock(ApplicationEventPublisher.class));
    private final KafkaOutboxDispatcher dispatcher = new KafkaOutboxDispatcher(outbox, mock(NotificationService.class), kafka, new ObjectMapper(), logs, new TraceFlow());
    private final KafkaOutboxEvent event = new KafkaOutboxEvent("topic", "room", KafkaOutboxPayloadType.CHAT_MESSAGE, "{}", null);

    @BeforeEach
    void readyEvent() {
        ReflectionTestUtils.setField(event, "id", 1L);
        when(repository.readyIds(any(), any())).thenReturn(List.of(1L));
        when(repository.findForUpdateById(1L)).thenReturn(Optional.of(event));
    }

    @Test
    void recordsBrokerSuccessBeforeOutboxDelete() {
        when(repository.deleteClaim(eq(1L), anyString())).thenReturn(1);
        when(kafka.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenReturn(CompletableFuture.completedFuture(null));
        KafkaDispatchResult result = dispatcher.publishPendingEvents();
        assertFalse(result.failed());
        org.junit.jupiter.api.Assertions.assertEquals(1, result.processedCount());
        InOrder order = org.mockito.Mockito.inOrder(kafka, logs, repository);
        order.verify(kafka).send(ArgumentMatchers.<ProducerRecord<String, Object>>any());
        order.verify(logs).record(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SUCCESS, 1L, 1, 1, null, null);
        order.verify(repository).deleteClaim(1L, event.getDispatchToken());
    }

    @Test
    void exhaustedOutboxLogsDeadLetter() {
        for (int i = 0; i < 9; i++) event.recordFailure("failed", LocalDateTime.now());
        RuntimeException failure = new IllegalStateException("Kafka down");
        when(kafka.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenThrow(failure);
        assertTrue(dispatcher.publishPendingEvents().failed());
        verify(logs).afterCommit(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.DEAD_LETTER, 1L, 1, 10, failure);
    }

    @Test
    void failedPublishShouldPersistFiveSecondBackoff() {
        LocalDateTime beforeDispatch = LocalDateTime.now();
        IllegalStateException failure = new IllegalStateException("Kafka unavailable");
        when(kafka.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenThrow(failure);

        KafkaDispatchResult result = dispatcher.publishPendingEvents();

        assertTrue(result.failed());
        assertNotNull(result.retryAt());
        assertTrue(result.retryAt().isAfter(beforeDispatch.plusSeconds(4)));
        assertTrue(result.retryAt().isBefore(beforeDispatch.plusSeconds(7)));
        assertTrue(event.getNextAttemptAt().isEqual(result.retryAt()));
        assertFalse(event.isDeadLettered());
        verify(logs).afterCommit(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.RETRY_SCHEDULED, 1L, 1, 1, failure);
    }

}

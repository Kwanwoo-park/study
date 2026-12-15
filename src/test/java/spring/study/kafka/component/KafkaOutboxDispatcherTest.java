package spring.study.kafka.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.Pageable;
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
import static org.mockito.Mockito.verify;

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
    @Test
    void recordsBrokerSuccessBeforeOutboxDelete() {
        KafkaOutboxEventRepository repository = mock(KafkaOutboxEventRepository.class);
        KafkaTemplate<String, Object> kafka = mock();
        IntegrationEventLogService logs = mock(IntegrationEventLogService.class);
        KafkaOutboxDispatcher dispatcher = new KafkaOutboxDispatcher(new KafkaOutboxEventService(repository, mock(ApplicationEventPublisher.class)), mock(NotificationService.class), kafka, new ObjectMapper(), logs);
        KafkaOutboxEvent event = new KafkaOutboxEvent("topic", "room", KafkaOutboxPayloadType.CHAT_MESSAGE, "{}");
        when(repository.findForUpdateByDeadLetteredFalseAndNextAttemptAtIsNullOrDeadLetteredFalseAndNextAttemptAtLessThanEqualOrderByIdAsc(any(), any())).thenReturn(List.of(event));
        when(kafka.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenReturn(CompletableFuture.completedFuture(null));
        assertFalse(dispatcher.publishPendingEvents().failed());
        InOrder order = org.mockito.Mockito.inOrder(kafka, logs, repository);
        order.verify(kafka).send(ArgumentMatchers.<ProducerRecord<String, Object>>any());
        order.verify(logs).record(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SUCCESS, null, 1, 1, null, null);
        order.verify(repository).delete(event);
    }

    @Test
    void exhaustedOutboxLogsDeadLetter() {
        KafkaOutboxEventRepository repository = mock(KafkaOutboxEventRepository.class);
        KafkaTemplate<String, Object> kafka = mock();
        IntegrationEventLogService logs = mock(IntegrationEventLogService.class);
        KafkaOutboxDispatcher dispatcher = new KafkaOutboxDispatcher(new KafkaOutboxEventService(repository, mock(ApplicationEventPublisher.class)), mock(NotificationService.class), kafka, new ObjectMapper(), logs);
        KafkaOutboxEvent event = new KafkaOutboxEvent("topic", "room", KafkaOutboxPayloadType.CHAT_MESSAGE, "{}");
        for (int i = 0; i < 9; i++) event.recordFailure("failed", LocalDateTime.now());
        when(repository.findForUpdateByDeadLetteredFalseAndNextAttemptAtIsNullOrDeadLetteredFalseAndNextAttemptAtLessThanEqualOrderByIdAsc(any(), any())).thenReturn(List.of(event));
        RuntimeException failure = new IllegalStateException("Kafka down");
        when(kafka.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenThrow(failure);
        assertTrue(dispatcher.publishPendingEvents().failed());
        verify(logs).afterCommit(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.DEAD_LETTER, null, 1, 10, failure);
    }

    @Test
    void failedPublishShouldPersistFiveSecondBackoff() {
        KafkaOutboxEventRepository repository = mock(KafkaOutboxEventRepository.class);
        NotificationService notificationService = mock(NotificationService.class);
        KafkaTemplate<String, Object> kafkaTemplate = mock();
        IntegrationEventLogService logs = mock(IntegrationEventLogService.class);
        KafkaOutboxDispatcher dispatcher = new KafkaOutboxDispatcher(new KafkaOutboxEventService(repository, mock(ApplicationEventPublisher.class)), notificationService, kafkaTemplate, new ObjectMapper(), logs);
        KafkaOutboxEvent event = new KafkaOutboxEvent("topic", "room-1", KafkaOutboxPayloadType.CHAT_MESSAGE, "{}");
        LocalDateTime beforeDispatch = LocalDateTime.now();
        when(repository.findForUpdateByDeadLetteredFalseAndNextAttemptAtIsNullOrDeadLetteredFalseAndNextAttemptAtLessThanEqualOrderByIdAsc(any(LocalDateTime.class), any(Pageable.class))).thenReturn(List.of(event));
        IllegalStateException failure = new IllegalStateException("Kafka unavailable");
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenThrow(failure);

        KafkaDispatchResult result = dispatcher.publishPendingEvents();

        assertTrue(result.failed());
        assertNotNull(result.retryAt());
        assertTrue(result.retryAt().isAfter(beforeDispatch.plusSeconds(4)));
        assertTrue(result.retryAt().isBefore(beforeDispatch.plusSeconds(7)));
        assertTrue(event.getNextAttemptAt().isEqual(result.retryAt()));
        assertFalse(event.isDeadLettered());
        verify(logs).afterCommit(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.RETRY_SCHEDULED, null, 1, 1, failure);
    }

}

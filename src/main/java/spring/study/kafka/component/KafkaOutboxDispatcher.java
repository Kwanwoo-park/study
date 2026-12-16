package spring.study.kafka.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.SerializationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.kafka.config.KafkaTopics;
import spring.study.kafka.dto.KafkaDispatchResult;
import spring.study.kafka.dto.KafkaOutboxClaim;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.notification.service.NotificationService;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaOutboxDispatcher {
    private static final PageRequest BATCH = PageRequest.of(0, 100);
    private static final int ACK_TIMEOUT_SECONDS = 10;

    private final KafkaOutboxEventService outbox;
    private final NotificationService notifications;
    private final KafkaTemplate<String, Object> kafka;
    private final ObjectMapper mapper;
    private final IntegrationEventLogService logs;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public KafkaDispatchResult publishPendingEvents() {
        var now = LocalDateTime.now();
        var ids = outbox.readyIds(now, BATCH);
        if (ids.isEmpty()) return KafkaDispatchResult.waiting(outbox.nextWakeup(now));

        int processed = 0;
        for (long id : ids) {
            var claim = outbox.claim(id);
            if (claim == null) continue;

            boolean published;
            try {
                published = publish(claim);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return KafkaDispatchResult.failed(processed, claim.expiresAt());
            } catch (Exception error) {
                var failure = recordFailure(claim, error);
                if (failure != null && !isEventFailure(error))
                    return KafkaDispatchResult.failed(processed, failure.retryAt());
                continue;
            }

            if (complete(claim, published)) processed++;
        }
        // Even a short batch can release the next message in a room. The final empty
        // pass also picks up the earliest outstanding retry across all streams.
        return KafkaDispatchResult.drain(processed);
    }

    private boolean publish(KafkaOutboxClaim claim) throws JsonProcessingException, ExecutionException, InterruptedException, TimeoutException {
        Object payload = switch (claim.type()) {
            case CHAT_MESSAGE -> mapper.readValue(claim.payload(), ChatMessageRequestDto.class);
            case NOTIFICATION -> notifications.findForDelivery(Long.valueOf(claim.payload()));
        };
        if (payload == null) return false;

        var record = new ProducerRecord<>(claim.topic(), claim.key(), payload);
        record.headers().add(KafkaTopics.EVENT_ID_HEADER, ("outbox-" + claim.id()).getBytes(StandardCharsets.UTF_8));
        kafka.send(record).get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    private boolean complete(KafkaOutboxClaim claim, boolean published) {
        var route = IntegrationEventLogRoute.kafka(claim.topic());
        if (published) logs.record(route, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SUCCESS, claim.id(), 1, claim.attempt(), null, null);
        boolean completed = outbox.complete(claim);
        if (completed && !published) logs.afterCommit(route, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SKIPPED, claim.id(), 1, claim.attempt(), null);
        return completed;
    }

    private KafkaOutboxEventService.Failure recordFailure(KafkaOutboxClaim claim, Exception error) {
        var failure = outbox.fail(claim, error.getMessage(), LocalDateTime.now());
        if (failure == null) return null;
        var outcome = failure.deadLettered() ? IntegrationEventLogOutcome.DEAD_LETTER : IntegrationEventLogOutcome.RETRY_SCHEDULED;
        logs.afterCommit(IntegrationEventLogRoute.kafka(claim.topic()), IntegrationEventLogOperation.PUBLISH, outcome, claim.id(), 1, claim.attempt(), error);
        log.warn("Kafka outbox publish failed. eventId={}, attempt={}, retryAt={}, type={}", claim.id(), claim.attempt(), failure.retryAt(), error.getClass().getSimpleName());
        return failure;
    }

    private boolean isEventFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof JsonProcessingException || cause instanceof IllegalArgumentException
                    || cause instanceof SerializationException || cause instanceof RecordTooLargeException) return true;
        }
        return false;
    }
}

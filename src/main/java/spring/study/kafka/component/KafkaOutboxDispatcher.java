package spring.study.kafka.component;

import spring.study.kafka.config.KafkaTopics;

import spring.study.common.trace.TraceFlow;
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
import spring.study.kafka.dto.KafkaDispatchResult;
import spring.study.kafka.dto.KafkaOutboxClaim;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.List;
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
    private final TraceFlow traces;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public KafkaDispatchResult publishPendingEvents() {
        LocalDateTime now = LocalDateTime.now();
        List<Long> ids = outbox.readyIds(now, BATCH);
        if (ids.isEmpty()) return KafkaDispatchResult.waiting(outbox.nextWakeup(now));

        int processed = 0;
        for (long id : ids) {
            KafkaOutboxClaim claim = outbox.claim(id);
            if (claim == null) continue;

            long start = System.currentTimeMillis();
            boolean published;
            try {
                published = publish(claim);
                traces.add(claim.traceId(), start, TraceFlow.Stage.KAFKA_SEND, published ? TraceFlow.Result.OK : TraceFlow.Result.SKIPPED);
            } catch (InterruptedException interrupted) {
                traces.add(claim.traceId(), start, TraceFlow.Stage.KAFKA_SEND, TraceFlow.Result.FAILED);
                Thread.currentThread().interrupt();
                return KafkaDispatchResult.failed(processed, claim.expiresAt());
            } catch (Exception error) {
                KafkaOutboxEventService.Failure failure = recordFailure(claim, error);
                traces.add(claim.traceId(), start, TraceFlow.Stage.KAFKA_SEND, failureResult(failure));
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
            case ACTIVITY -> mapper.readValue(claim.payload(), spring.study.activity.Activity.class);
            case NOTIFICATION -> notifications.findForDelivery(Long.valueOf(claim.payload()));
        };
        if (payload == null) return false;

        ProducerRecord<String, Object> record = new ProducerRecord<>(claim.topic(), claim.key(), payload);
        if (KafkaTopics.NOTIFICATION.equals(claim.topic()))
            record.headers().add(KafkaTopics.SPLIT_DELIVERY, new byte[]{1});
        KafkaEventHeaders.write(record.headers(), claim.id(), claim.traceId());
        kafka.send(record).get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    private boolean complete(KafkaOutboxClaim claim, boolean published) {
        IntegrationEventLogRoute route = IntegrationEventLogRoute.kafka(claim.topic());
        if (published) logs.record(route, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SUCCESS, claim.id(), 1, claim.attempt(), null, null);
        boolean completed = outbox.complete(claim);
        if (completed && !published) logs.afterCommit(route, IntegrationEventLogOperation.PUBLISH, IntegrationEventLogOutcome.SKIPPED, claim.id(), 1, claim.attempt(), null);
        return completed;
    }

    private KafkaOutboxEventService.Failure recordFailure(KafkaOutboxClaim claim, Exception error) {
        KafkaOutboxEventService.Failure failure = outbox.fail(claim, error.getMessage(), LocalDateTime.now());
        if (failure == null) return null;
        IntegrationEventLogOutcome outcome = failure.deadLettered()
                ? IntegrationEventLogOutcome.DEAD_LETTER : IntegrationEventLogOutcome.RETRY_SCHEDULED;
        logs.afterCommit(IntegrationEventLogRoute.kafka(claim.topic()), IntegrationEventLogOperation.PUBLISH, outcome, claim.id(), 1, claim.attempt(), error);
        log.warn("Kafka outbox publish failed. eventId={}, attempt={}, retryAt={}, type={}", claim.id(), claim.attempt(), failure.retryAt(), error.getClass().getSimpleName());
        return failure;
    }

    private static TraceFlow.Result failureResult(KafkaOutboxEventService.Failure failure) {
        if (failure == null) return TraceFlow.Result.FAILED;
        return failure.deadLettered() ? TraceFlow.Result.DEAD_LETTER : TraceFlow.Result.RETRY;
    }

    private boolean isEventFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof JsonProcessingException || cause instanceof IllegalArgumentException
                    || cause instanceof SerializationException || cause instanceof RecordTooLargeException) return true;
        }
        return false;
    }
}

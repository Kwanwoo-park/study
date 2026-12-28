package spring.study.kafka.component;

import spring.study.common.trace.TraceFlow;
import spring.study.activity.Activity;
import spring.study.activity.Activity.Kind;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Transactional;
import spring.study.kafka.config.KafkaTopics;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;
import spring.study.kafka.dto.KafkaOutboxDispatchRequestedEvent;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.notification.dto.NotificationDispatch;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;

@Component
@RequiredArgsConstructor
public class MessageProducer implements ApplicationListener<PayloadApplicationEvent<NotificationDispatch>> {
    private final KafkaOutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final IntegrationEventLogService eventLogs;
    private final TraceFlow traces;

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void view(Activity view) {
        activity(view);
    }

    @EventListener
    @Transactional
    public void activity(Activity activity) {
        try {
            enqueue(KafkaTopics.ACTIVITY, activity.key(), KafkaOutboxPayloadType.ACTIVITY,
                    objectMapper.writeValueAsString(activity));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize activity", error);
        }
    }

    @EventListener
    public void published(spring.study.studio.social.Mention mention) {
        if (mention.reply() == null && mention.sender() != null)
            activity(Activity.of(mention.comment() == null ? Kind.BOARD : Kind.COMMENT, mention.sender().getId(),
                    mention.post().getId(), mention.comment()));
    }

    public void sendMessage(ChatMessageRequestDto message) {
        try {
            enqueue(KafkaTopics.CHAT, message.getRoomId(), KafkaOutboxPayloadType.CHAT_MESSAGE, objectMapper.writeValueAsString(message));
        } catch (JsonProcessingException exception) {
            recordFailure(IntegrationEventLogRoute.CHAT, exception);
            throw new IllegalStateException("채팅 메시지를 발행 대기열에 저장할 수 없습니다", exception);
        }
    }

    @Override
    public boolean supportsAsyncExecution() {
        // The outbox insert must participate in the transaction that saved the notification.
        return false;
    }

    @Override
    public void onApplicationEvent(PayloadApplicationEvent<NotificationDispatch> event) {
        NotificationDispatch notification = event.getPayload();
        activity(Activity.personal(Kind.NOTIFICATION, notification.memberId()));
        enqueue(KafkaTopics.NOTIFICATION, Long.toString(notification.memberId()), KafkaOutboxPayloadType.NOTIFICATION, Long.toString(notification.notificationId()));
    }

    private void enqueue(String topic, String key, KafkaOutboxPayloadType type, String payload) {
        IntegrationEventLogRoute route = IntegrationEventLogRoute.kafka(topic);
        try {
            KafkaOutboxEvent event = KafkaOutboxEvent.builder().topic(topic).eventKey(key)
                    .payloadType(type).payload(payload).traceId(traces.link()).build();
            long start = System.currentTimeMillis();
            outboxRepository.save(event);
            traces.outbox(event.getTraceId(), start);
            eventLogs.afterCommit(route, IntegrationEventLogOperation.QUEUE, IntegrationEventLogOutcome.QUEUED, event.getId(), 1, null, null);
            eventPublisher.publishEvent(new KafkaOutboxDispatchRequestedEvent());
        } catch (RuntimeException exception) {
            recordFailure(route, exception);
            throw exception;
        }
    }

    private void recordFailure(IntegrationEventLogRoute route, Exception exception) {
        eventLogs.record(route, IntegrationEventLogOperation.QUEUE, IntegrationEventLogOutcome.FAILED, null, 1, exception);
    }
}

package spring.study.kafka.component;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRealtimePublisher;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.trace.TraceFlow;
import spring.study.common.trace.TraceFlow.Result;
import spring.study.common.trace.TraceFlow.Stage;
import spring.study.kafka.config.KafkaTopics;
import spring.study.member.service.MemberService;
import spring.study.notification.component.NotificationRealtimePublisher;
import spring.study.notification.entity.Notification;
import spring.study.notification.push.PushDelivery;
import spring.study.notification.service.NotificationService;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class MessageConsumer {
    private final ChatRealtimePublisher liveChat;
    private final MemberService memberService;
    private final ChatRoomService roomService;
    private final ChatMessageService messageService;
    private final NotificationRealtimePublisher liveNotifications;
    private final IntegrationEventLogService eventLogs;
    private final NotificationService notificationService;
    private final PushDelivery pushDelivery;
    private final TraceFlow traces;

    @KafkaListener(topics = KafkaTopics.CHAT, containerFactory = "chatBatchKafkaListenerContainerFactory")
    public void consume(@Payload List<ChatMessageRequestDto> messages, @Header(KafkaHeaders.BATCH_CONVERTED_HEADERS) List<Map<String, Object>> headers) {
        long start = System.currentTimeMillis();
        var ids = KafkaEventHeaders.chatTraces(messages, headers);
        try {
            if (messageService.checkMessage(messages).isEmpty()) return;
            for (var message : save(messages)) {
                String trace = ids.get(message);
                traces.add(trace, start, Stage.CHAT_DB, Result.OK);
                try (var scope = traces.open(trace)) {
                    liveChat.publish(message);
                }
            }
            ids.values().forEach(id -> traces.add(id, start, Stage.KAFKA_CHAT, Result.OK));
            eventLogs.record(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SUCCESS, null, messages.size(), null);
        } catch (RuntimeException exception) {
            ids.values().forEach(id -> traces.add(id, start, Stage.KAFKA_CHAT, Result.FAILED));
            eventLogs.record(IntegrationEventLogRoute.CHAT, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.FAILED, null, messages == null ? 0 : messages.size(), exception);
            throw exception;
        }
    }

    private List<ChatMessageRequestDto> save(List<ChatMessageRequestDto> messages) {
        var roomIds = new HashSet<String>();
        var emails = new HashSet<String>();
        var messageIds = new ArrayList<String>(messages.size());
        for (var message : messages) {
            roomIds.add(message.getRoomId());
            emails.add(message.getEmail());
            messageIds.add(message.getId());
        }
        var rooms = roomService.findByRoomIdIn(roomIds);
        var members = memberService.findByEmailIn(emails);
        var existing = messageService.findAllById(messageIds);
        return messageService.saveBatch(rooms, members, existing, messages);
    }

    @KafkaListener(topics = KafkaTopics.NOTIFICATION, containerFactory = "notificationKafkaListenerContainerFactory")
    public void consumeNotification(ConsumerRecord<String, Notification> record) {
        deliver(record, false);
    }

    @KafkaListener(topics = KafkaTopics.NOTIFICATION, groupId = "${group-id}.push",
            properties = {"auto.offset.reset=earliest", "max.poll.records=10"}, containerFactory = "pushKafkaListenerContainerFactory")
    public void consumePush(ConsumerRecord<String, Notification> record) {
        deliver(record, true);
    }

    private void deliver(ConsumerRecord<String, Notification> record, boolean push) {
        var channel = record.headers().lastHeader(KafkaTopics.REPLAY_CHANNEL);
        // The existing group owns unsplit records. A newly created push group must not resend history.
        boolean legacy = channel == null && record.headers().lastHeader(KafkaTopics.SPLIT_DELIVERY) == null;
        if (legacy && push) return;
        if (channel != null && !(push ? "PUSH" : "WEB").equals(
                new String(channel.value(), java.nio.charset.StandardCharsets.UTF_8))) return;
        Notification notification = record.value();
        long start = System.currentTimeMillis();
        String id = KafkaEventHeaders.traceId(record.headers());
        try (var scope = traces.open(id)) {
            if (notification == null || notification.getId() == null) throw new IllegalArgumentException("Invalid notification event");
            Notification current = notificationService.findForDelivery(notification.getId());
            if (current == null) {
                traces.add(start, Stage.KAFKA_NOTIFICATION, Result.SKIPPED);
                eventLogs.record(IntegrationEventLogRoute.NOTIFICATION, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SKIPPED, notification.getId(), 1, null);
                return;
            }
            if (!push) liveNotifications.publish(current, KafkaEventHeaders.eventId(record.headers()));
            if (push || legacy) pushDelivery.deliver(current);
            traces.add(start, Stage.KAFKA_NOTIFICATION, Result.OK);
            eventLogs.record(IntegrationEventLogRoute.NOTIFICATION, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SUCCESS, notification.getId(), 1, null);
        } catch (RuntimeException exception) {
            traces.add(id, start, Stage.KAFKA_NOTIFICATION, Result.FAILED);
            eventLogs.record(IntegrationEventLogRoute.NOTIFICATION, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.FAILED, notification == null ? null : notification.getId(), 1, exception);
            throw exception;
        }
    }

}

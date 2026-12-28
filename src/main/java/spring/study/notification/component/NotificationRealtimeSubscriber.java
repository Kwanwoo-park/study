package spring.study.notification.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationRealtimeSubscriber implements MessageListener {
    private final ObjectMapper objectMapper;
    private final NotificationStreams streams;
    private final IntegrationEventLogService eventLogs;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        IntegrationEventLogRoute route = NotificationRealtimePublisher.READ_CHANNEL.equals(channel)
                ? IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ
                : IntegrationEventLogRoute.REALTIME_NOTIFICATION;
        Long notificationId = null;
        try {
            if (route == IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ) {
                NotificationReadState read = objectMapper.readValue(message.getBody(), NotificationReadState.class);
                notificationId = read.notificationId();
                streams.read(read);
            } else {
                NotificationRealtimeEvent event = objectMapper.readValue(message.getBody(), NotificationRealtimeEvent.class);
                notificationId = event.id();
                streams.notifyMember(event);
            }
            eventLogs.record(route, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SUCCESS,
                    notificationId, 1, null);
        } catch (Exception exception) {
            eventLogs.record(route, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.FAILED,
                    notificationId, 1, exception);
            log.error("Redis 실시간 알림 처리 실패", exception);
        }
    }
}

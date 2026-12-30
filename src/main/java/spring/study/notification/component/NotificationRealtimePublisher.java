package spring.study.notification.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.common.trace.TraceFlow;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.entity.Notification;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Component
@RequiredArgsConstructor
public class NotificationRealtimePublisher {
    public static final String CHANNEL = "notification-events";
    public static final String READ_CHANNEL = "notification-read-events";
    private static final DefaultRedisScript<Long> PUBLISH_ONCE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then return -1 end
            local subscribers = redis.call('PUBLISH', ARGV[1], ARGV[2])
            if subscribers > 0 then redis.call('SET', KEYS[1], '1', 'EX', ARGV[3]) end
            return subscribers
            """, Long.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;
    private final IntegrationEventLogService eventLogs;
    private final KafkaOperationsProperties properties;
    private final TraceFlow traces;

    public void publish(Notification notification) {
        publish(notification, null);
    }

    public void publishReadState(NotificationReadState read) {
        try {
            Long subscribers = redisTemplate.convertAndSend(READ_CHANNEL, objectMapper.writeValueAsString(read));

            if (subscribers == 0)
                throw new IllegalStateException("No notification read subscribers available");

            eventLogs.record(IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ, IntegrationEventLogOperation.PUBLISH,
                    IntegrationEventLogOutcome.SUCCESS, read.notificationId(), 1, null, subscribers, null);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Notification read state serialization failed", exception);
        } catch (RuntimeException exception) {
            eventLogs.record(IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ, IntegrationEventLogOperation.PUBLISH,
                    IntegrationEventLogOutcome.FAILED, read.notificationId(), 1, exception);

            throw exception;
        }
    }

    public void publish(Notification notification, String eventId) {
        long start = System.currentTimeMillis();
        try {
            String payload = objectMapper.writeValueAsString(NotificationRealtimeEvent.from(notification));
            long subscribers = publishOnce(payload, eventId);
            recordDelivery(notification, start, subscribers);
        } catch (JsonProcessingException exception) {
            recordFailure(notification, start, exception);
            throw new IllegalStateException("실시간 알림을 직렬화할 수 없습니다", exception);
        } catch (RuntimeException exception) {
            recordFailure(notification, start, exception);
            throw exception;
        }
    }

    private long publishOnce(String payload, String eventId) {
        String identity = eventId == null ? payload : eventId;
        String key = "notification:delivered:" + fingerprint(identity);
        String ttl = Long.toString(properties.getDedupTtlSeconds());
        return redisTemplate.execute(PUBLISH_ONCE, List.of(key), CHANNEL, payload, ttl);
    }

    private void recordDelivery(Notification notification, long start, long subscribers) {
        IntegrationEventLogOutcome outcome;
        TraceFlow.Result result;
        if (subscribers == -1) {
            outcome = IntegrationEventLogOutcome.DUPLICATE;
            result = TraceFlow.Result.DUPLICATE;
        } else if (subscribers == 0) {
            outcome = IntegrationEventLogOutcome.NO_SUBSCRIBERS;
            result = TraceFlow.Result.NO_SUBSCRIBERS;
        } else {
            outcome = IntegrationEventLogOutcome.SUCCESS;
            result = TraceFlow.Result.OK;
        }
        traces.add(start, TraceFlow.Stage.REDIS_PUBLISH, result);
        eventLogs.record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.PUBLISH,
                outcome, notification.getId(), 1, null, subscribers < 0 ? null : subscribers, null);
    }

    private void recordFailure(Notification notification, long start, Throwable error) {
        traces.add(start, TraceFlow.Stage.REDIS_PUBLISH, TraceFlow.Result.FAILED);
        eventLogs.record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.PUBLISH,
                IntegrationEventLogOutcome.FAILED, notification == null ? null : notification.getId(), 1, error);
    }

    private static String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

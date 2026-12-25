package spring.study.chat.component;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.jwt.dto.DeviceSessionRevoked;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
@Slf4j
@ConditionalOnProperty(name = "study.chat.cluster.enabled", havingValue = "true")
public class SessionRevocationRelay implements MessageListener {
    private final String instance = UUID.randomUUID().toString();
    private final StringRedisTemplate redis;
    private final ApplicationEventPublisher events;
    private final String topic;

    public SessionRevocationRelay(StringRedisTemplate redis, ApplicationEventPublisher events,
            @Value("${study.chat.cluster.topic:study:chat:cluster:v1}") String channel) {
        this.redis = redis;
        this.events = events;
        this.topic = channel + ":session-revoked";
    }

    public String topic() { return topic; }

    @TransactionalEventListener
    public void publish(DeviceSessionRevoked event) {
        try {
            redis.convertAndSend(topic, instance + ":" + event.sessionId());
        } catch (RuntimeException unavailable) {
            log.warn("실시간 세션 종료 전달 실패. 다음 세션 점검에서 연결을 정리합니다.");
        }
    }

    // A remote close is local I/O only. It must never re-publish or repeat DB mutations.
    public record RemoteClose(String sessionId) {}

    @Override
    public void onMessage(Message message, byte[] pattern) {
        if (message.getBody().length != 73) return;
        String text = new String(message.getBody(), StandardCharsets.US_ASCII);
        if (!text.matches("[a-f0-9-]{36}:[a-f0-9-]{36}") || text.startsWith(instance + ":")) return;
        events.publishEvent(new RemoteClose(text.substring(37)));
    }
}

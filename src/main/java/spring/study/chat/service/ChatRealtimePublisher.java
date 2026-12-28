package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.common.trace.TraceFlow;
import spring.study.common.trace.TraceFlow.Result;
import spring.study.common.trace.TraceFlow.Stage;
import spring.study.kafka.config.KafkaOperationsProperties;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class ChatRealtimePublisher {
    private final StringRedisTemplate redis;
    private final SimpMessagingTemplate messaging;
    private final KafkaOperationsProperties properties;
    private final TraceFlow traces;

    public void publish(ChatMessageRequestDto message) {
        String key = "chat:realtime:delivered:" + message.getId();

        Result check = traces.measure(Stage.REDIS_CHECK, () -> Boolean.TRUE.equals(redis.hasKey(key))
                ? Result.DUPLICATE : Result.OK);
        if (check == Result.DUPLICATE) return;

        traces.run(Stage.WEBSOCKET, () -> messaging.convertAndSend("/sub/chat/room/" + message.getRoomId(), message));
        // Only mark after handing off to STOMP: failed sends must remain retryable.
        traces.run(Stage.REDIS_MARK, () -> redis.opsForValue().set(key, "1", Duration.ofSeconds(properties.getDedupTtlSeconds())));
    }
}

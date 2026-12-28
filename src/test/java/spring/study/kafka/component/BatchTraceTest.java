package spring.study.kafka.component;

import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRealtimePublisher;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.trace.TraceFlow;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.kafka.config.KafkaTopics;
import spring.study.member.service.MemberService;
import spring.study.notification.component.NotificationRealtimePublisher;
import spring.study.notification.push.PushDelivery;
import spring.study.notification.service.NotificationService;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BatchTraceTest {
    @Test void malformedHeadersAndOlderRecordsRemainUntraced() {
        ChatMessageRequestDto dto = ChatMessageRequestDto.builder().id("legacy").build();
        RecordHeaders header = new RecordHeaders();
        KafkaEventHeaders.write(header, 7L, null);
        assertThat(KafkaEventHeaders.eventId(header)).isEqualTo("outbox-7");
        assertThat(KafkaEventHeaders.traceId(header)).isNull();
        header.add(KafkaTopics.TRACE_HEADER, "x".repeat(36).getBytes(StandardCharsets.US_ASCII));
        assertThat(KafkaEventHeaders.traceId(header)).isNull();
        assertThat(KafkaEventHeaders.chatTraces(List.of(dto), List.of(Map.of(KafkaTopics.TRACE_HEADER, 7)))).isEmpty();
    }

    @Test void failedSocketHandoffIsTracedAndDoesNotMarkTheMessageDelivered() {
        TraceFlow traces = new TraceFlow();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SimpMessagingTemplate socket = mock(SimpMessagingTemplate.class);
        ChatRealtimePublisher chat = new ChatRealtimePublisher(redis, socket, new KafkaOperationsProperties(), traces);
        ChatMessageRequestDto message = ChatMessageRequestDto.builder().id("retry").roomId("a").build();
        IllegalStateException failure = new IllegalStateException("send failed");
        doThrow(failure).when(socket).convertAndSend("/sub/chat/room/a", message);
        try (TraceFlow.Scope ignored = traces.open(UUID.randomUUID().toString())) {
            assertThatThrownBy(() -> chat.publish(message)).isSameAs(failure);
        }
        verify(redis, never()).opsForValue();
        assertThat(traces.drain()).last().satisfies(step -> {
            assertThat(step.stage()).isEqualTo(TraceFlow.Stage.WEBSOCKET);
            assertThat(step.result()).isEqualTo(TraceFlow.Result.FAILED);
        });
    }

    @Test void skippingTheFirstRecordDoesNotShiftTheTraceOfTheNextWebSocketSend() {
        TraceFlow traces = new TraceFlow();
        ChatMessageService service = mock(ChatMessageService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
        SimpMessagingTemplate socket = mock(SimpMessagingTemplate.class);
        ChatRealtimePublisher chat = new ChatRealtimePublisher(redis, socket, new KafkaOperationsProperties(), traces);
        MessageConsumer consumer = new MessageConsumer(chat, mock(MemberService.class), mock(ChatRoomService.class), service,
                mock(NotificationRealtimePublisher.class), mock(IntegrationEventLogService.class), mock(NotificationService.class), mock(PushDelivery.class), traces);
        ChatMessageRequestDto first = ChatMessageRequestDto.builder().id("hidden").roomId("a").build();
        ChatMessageRequestDto second = ChatMessageRequestDto.builder().id("visible").roomId("b").build();
        List<ChatMessageRequestDto> batch = List.of(first, second);
        when(service.checkMessage(batch)).thenReturn(batch);
        when(service.saveBatch(any(), any(), any(), eq(batch))).thenReturn(List.of(second));
        when(redis.hasKey(anyString())).thenReturn(false);
        String id1 = UUID.randomUUID().toString();
        String id2 = UUID.randomUUID().toString();
        consumer.consume(batch, List.of(Map.of(KafkaTopics.TRACE_HEADER, id1.getBytes(StandardCharsets.US_ASCII)),
                Map.of(KafkaTopics.TRACE_HEADER, id2.getBytes(StandardCharsets.US_ASCII))));
        verify(socket).convertAndSend("/sub/chat/room/b", second);

        List<TraceFlow.Step> recorded = traces.drain();
        assertThat(recorded.stream().filter(r -> r.traceId().equals(id1))).extracting(TraceFlow.Step::stage)
                .containsExactly(TraceFlow.Stage.KAFKA_CHAT);
        assertThat(recorded.stream().filter(r -> r.traceId().equals(id2))).extracting(TraceFlow.Step::stage)
                .containsExactly(TraceFlow.Stage.CHAT_DB, TraceFlow.Stage.REDIS_CHECK, TraceFlow.Stage.WEBSOCKET,
                        TraceFlow.Stage.REDIS_MARK, TraceFlow.Stage.KAFKA_CHAT);
        assertThat(traces.link()).isNotEqualTo(id2);
    }
}

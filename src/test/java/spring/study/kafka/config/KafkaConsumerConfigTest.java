package spring.study.kafka.config;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.config.MethodKafkaListenerEndpoint;
import org.springframework.kafka.listener.BatchMessageListener;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.support.DefaultKafkaHeaderMapper;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.common.config.JacksonConfig;
import spring.study.kafka.component.KafkaEventLogRetryListener;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class KafkaConsumerConfigTest {
    @Test
    void chatListenerDecodesTheChatSchemaAndKeepsHeadersAsBytes() throws NoSuchMethodException {
        var mapper = new JacksonConfig().objectMapper();
        var config = new KafkaConsumerConfig("localhost:29092", "test", mapper, 100, 1000, new KafkaOperationsProperties());
        var factory = config.chatBatchKafkaListenerContainerFactory(
                mock(KafkaEventLogRetryListener.class), mock(DeadLetterPublishingRecoverer.class));

        var headers = new RecordHeaders();
        new DefaultKafkaHeaderMapper().fromHeaders(new MessageHeaders(Map.of("schema-version", 2)), headers);
        byte[] eventId = "outbox-1".getBytes(UTF_8);
        headers.add(KafkaTopics.EVENT_ID_HEADER, eventId);
        byte[] payload;
        try (var serializer = new JsonSerializer<Map<String, String>>(mapper)) {
            payload = serializer.serialize(KafkaTopics.CHAT, headers, Map.of(
                    "id", "message-1", "roomId", "room-1", "email", "sender@example.test",
                    "type", "TALK", "message", "hello", "replyToId", "message-0"));
        }

        var consumerFactory = config.chatBatchConsumerFactory();
        ChatMessageRequestDto chat;
        try (var deserializer = consumerFactory.getValueDeserializer()) {
            deserializer.configure(consumerFactory.getConfigurationProperties(), false);
            chat = deserializer.deserialize(KafkaTopics.CHAT, headers, payload);
        }

        var receiver = new ChatBatchReceiver();
        var handlerFactory = new DefaultMessageHandlerMethodFactory();
        handlerFactory.afterPropertiesSet();
        var endpoint = new MethodKafkaListenerEndpoint<String, ChatMessageRequestDto>();
        endpoint.setBean(receiver);
        endpoint.setMethod(ChatBatchReceiver.class.getMethod("receive", List.class, List.class));
        endpoint.setMessageHandlerMethodFactory(handlerFactory);
        endpoint.setTopics(KafkaTopics.CHAT);

        @SuppressWarnings("unchecked")
        var listener = (BatchMessageListener<String, ChatMessageRequestDto>) factory.createListenerContainer(endpoint)
                .getContainerProperties().getMessageListener();
        listener.onMessage(List.of(new ConsumerRecord<>(KafkaTopics.CHAT, 0, 0, -1,
                TimestampType.NO_TIMESTAMP_TYPE, -1, payload.length, "room-1", chat, headers, Optional.empty())), null, null);

        assertThat(receiver.messages).singleElement().satisfies(message -> {
            assertThat(message.getType()).isEqualTo(MessageType.TALK);
            assertThat(message.getMessage()).isEqualTo("hello");
            assertThat(message.getReplyToId()).isEqualTo("message-0");
        });
        assertThat(receiver.headers).singleElement().satisfies(converted -> {
            assertThat(converted.get("schema-version")).isInstanceOf(byte[].class);
            assertThat(converted.get(KafkaTopics.EVENT_ID_HEADER)).isEqualTo(eventId);
        });
    }

    static class ChatBatchReceiver {
        private List<ChatMessageRequestDto> messages;
        private List<Map<String, Object>> headers;

        public void receive(@Payload List<ChatMessageRequestDto> messages,
                            @Header(KafkaHeaders.BATCH_CONVERTED_HEADERS) List<Map<String, Object>> headers) {
            this.messages = messages;
            this.headers = headers;
        }
    }
}

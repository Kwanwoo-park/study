package spring.study.kafka.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.MethodKafkaListenerEndpoint;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.BatchMessageListener;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.support.JsonKafkaHeaderMapper;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.common.config.JacksonConfig;
import spring.study.kafka.component.KafkaEventLogRetryListener;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class KafkaConsumerConfigTest {
    @Test
    void chatReadsLegacyJsonAndKeepsRawHeaders() throws Exception {
        JacksonConfig mappers = new JacksonConfig();
        KafkaConsumerConfig config = new KafkaConsumerConfig("localhost:29092", "test", mappers.kafkaJsonMapper(),
                100, 1000, new KafkaOperationsProperties());
        ConcurrentKafkaListenerContainerFactory<String, ChatMessageRequestDto> factory = config.chatBatchListenerFactory(
                mock(KafkaEventLogRetryListener.class), mock(DeadLetterPublishingRecoverer.class));

        RecordHeaders headers = new RecordHeaders();
        headers.add("schema-version", "2".getBytes(UTF_8));
        headers.add(JsonKafkaHeaderMapper.JSON_TYPES, "{\"schema-version\":\"java.lang.Integer\"}".getBytes(UTF_8));
        headers.add("__TypeId__", "java.util.LinkedHashMap".getBytes(UTF_8));
        byte[] eventId = "outbox-1".getBytes(UTF_8);
        headers.add(KafkaTopics.EVENT_ID_HEADER, eventId);
        LocalDateTime registerTime = LocalDateTime.of(2026, 11, 17, 9, 15, 20, 123456000);
        byte[] payload = mappers.objectMapper().writeValueAsBytes(Map.of(
                "id", "message-1", "roomId", "room-1", "email", "sender@example.test",
                "type", "TALK", "message", "hello", "replyToId", "message-0",
                "registerTime", registerTime, "extraProperty", "ignored"));

        ConsumerFactory<String, ChatMessageRequestDto> consumerFactory = config.chatConsumerFactory();
        ChatMessageRequestDto chat;
        try (Deserializer<ChatMessageRequestDto> deserializer = consumerFactory.getValueDeserializer()) {
            deserializer.configure(consumerFactory.getConfigurationProperties(), false);
            chat = deserializer.deserialize(KafkaTopics.CHAT, headers, payload);
        }

        ChatBatchReceiver receiver = new ChatBatchReceiver();
        DefaultMessageHandlerMethodFactory handlerFactory = new DefaultMessageHandlerMethodFactory();
        handlerFactory.afterPropertiesSet();
        MethodKafkaListenerEndpoint<String, ChatMessageRequestDto> endpoint = new MethodKafkaListenerEndpoint<>();
        endpoint.setBean(receiver);
        endpoint.setMethod(ChatBatchReceiver.class.getMethod("receive", List.class, List.class));
        endpoint.setMessageHandlerMethodFactory(handlerFactory);
        endpoint.setTopics(KafkaTopics.CHAT);

        @SuppressWarnings("unchecked")
        BatchMessageListener<String, ChatMessageRequestDto> listener =
                (BatchMessageListener<String, ChatMessageRequestDto>) factory.createListenerContainer(endpoint)
                        .getContainerProperties().getMessageListener();
        listener.onMessage(List.of(new ConsumerRecord<>(KafkaTopics.CHAT, 0, 0, -1,
                TimestampType.NO_TIMESTAMP_TYPE, -1, payload.length, "room-1", chat, headers, Optional.empty())), null, null);

        assertThat(receiver.messages).singleElement().satisfies(message -> {
            assertThat(message.getType()).isEqualTo(MessageType.TALK);
            assertThat(message.getMessage()).isEqualTo("hello");
            assertThat(message.getReplyToId()).isEqualTo("message-0");
            assertThat(message.getRegisterTime()).isEqualTo(registerTime);
        });
        assertThat(receiver.headers).singleElement().satisfies(converted -> {
            assertThat(converted.get("schema-version")).isInstanceOf(byte[].class);
            assertThat(converted.get(KafkaTopics.EVENT_ID_HEADER)).isEqualTo(eventId);
        });
    }

    @Test
    void legacyReadersAndRawReplayStayCompatible() throws Exception {
        JacksonConfig mappers = new JacksonConfig();
        ObjectMapper legacyMapper = mappers.objectMapper();
        KafkaProducerConfig config = new KafkaProducerConfig("localhost:29092", mappers.kafkaJsonMapper());
        LocalDateTime registerTime = LocalDateTime.of(2026, 11, 17, 9, 15, 20, 123456000);
        Member member = Member.builder().id(7L).role(Role.USER).email("recipient@example.test").pwd("fixture-password").build();
        Notification notification = Notification.builder().id(12L).member(member).notiGroup(Group.ADMIN)
                .readStatus(Status.UNREAD).message("오늘 마감인 할 일").url("/todo").build();
        notification.changeRegisterTime(registerTime);

        try (Serializer<Object> serializer = config.producerFactory().getValueSerializer();
             Serializer<Object> recoverySerializer = config.recoveryProducerFactory().getValueSerializer()) {
            RecordHeaders headers = new RecordHeaders();
            byte[] payload = serializer.serialize(KafkaTopics.NOTIFICATION, headers, notification);
            Notification decoded = legacyMapper.readValue(payload, Notification.class);
            assertThat(decoded.getMember().getId()).isEqualTo(member.getId());
            assertThat(decoded.getNotiGroup()).isEqualTo(Group.ADMIN);
            assertThat(decoded.getMessage()).isEqualTo(notification.getMessage());
            assertThat(decoded.getRegisterTime()).isEqualTo(registerTime);
            assertThat(new String(payload, UTF_8)).doesNotContain("fixture-password");
            assertThat(headers.lastHeader("__TypeId__").value()).isEqualTo(Notification.class.getName().getBytes(UTF_8));
            assertThat(recoverySerializer.serialize(KafkaTopics.NOTIFICATION, notification)).isEqualTo(payload);

            byte[] replayPayload = {0, 1, -1, 42};
            assertThat(recoverySerializer.serialize(KafkaTopics.NOTIFICATION, new RecordHeaders(), replayPayload))
                    .isEqualTo(replayPayload);
        }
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

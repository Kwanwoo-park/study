package spring.study.kafka.config;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.SimpleKafkaHeaderMapper;
import org.springframework.kafka.support.converter.BatchMessagingMessageConverter;
import org.springframework.kafka.support.converter.MessagingMessageConverter;
import org.springframework.util.backoff.FixedBackOff;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.kafka.component.KafkaEventLogRetryListener;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import spring.study.notification.entity.Notification;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
public class KafkaConsumerConfig {
    private final String server;
    private final String groupId;
    private final JsonMapper mapper;
    private final int maxChatBatchSize;
    private final int chatFetchWaitMs;
    private final KafkaOperationsProperties operations;

    public KafkaConsumerConfig(@Qualifier("kafkaBootstrapServers") String server,
                               @Value("${group-id}") String groupId,
                               @Qualifier("kafkaJsonMapper") JsonMapper mapper,
                               @Value("${chat.kafka.batch.max-records}") int maxChatBatchSize,
                               @Value("${chat.kafka.batch.fetch-max-wait-ms}") int chatFetchWaitMs,
                               KafkaOperationsProperties operations) {
        this.server = server;
        this.groupId = groupId;
        this.mapper = mapper;
        this.maxChatBatchSize = maxChatBatchSize;
        this.chatFetchWaitMs = chatFetchWaitMs;
        this.operations = operations;
    }

    @Bean("chatBatchConsumerFactory")
    public ConsumerFactory<String, ChatMessageRequestDto> chatConsumerFactory() {
        Map<String, Object> config = baseConsumerConfig();

        config.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, maxChatBatchSize);
        config.put(ConsumerConfig.FETCH_MIN_BYTES_CONFIG, 1);
        config.put(ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, chatFetchWaitMs);

        return jsonConsumerFactory(config, ChatMessageRequestDto.class);
    }

    private Map<String, Object> baseConsumerConfig() {
        Map<String, Object> config = new HashMap<>();

        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, server);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);

        return config;
    }

    private <T> ConsumerFactory<String, T> jsonConsumerFactory(Map<String, Object> config, Class<T> payloadType) {
        return new DefaultKafkaConsumerFactory<>(config, StringDeserializer::new,
                () -> new ErrorHandlingDeserializer<>(new JacksonJsonDeserializer<>(payloadType, mapper, false)));
    }

    @Bean("notificationKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, Notification> notificationListenerFactory(
            KafkaEventLogRetryListener eventLogs,
            DeadLetterPublishingRecoverer recoverer) {

        return notifications(eventLogs, recoverer);
    }

    private ConcurrentKafkaListenerContainerFactory<String, Notification> notifications(
            KafkaEventLogRetryListener eventLogs, DeadLetterPublishingRecoverer recoverer) {
        ConcurrentKafkaListenerContainerFactory<String, Notification> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(jsonConsumerFactory(baseConsumerConfig(), Notification.class));
        factory.setRecordMessageConverter(rawHeaderConverter());

        factory.getContainerProperties().setMissingTopicsFatal(false);
        factory.setConcurrency(operations.getNotificationConcurrency());
        factory.setCommonErrorHandler(observedErrorHandler(eventLogs, recoverer));
        return factory;
    }

    @Bean("chatBatchKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, ChatMessageRequestDto> chatBatchListenerFactory(
            KafkaEventLogRetryListener eventLogs, DeadLetterPublishingRecoverer recoverer) {
        ConcurrentKafkaListenerContainerFactory<String, ChatMessageRequestDto> factory = new ConcurrentKafkaListenerContainerFactory<>();
        BatchMessagingMessageConverter converter = new BatchMessagingMessageConverter();
        // Keep inbound headers as bytes so producers cannot select Java types for them.
        converter.setHeaderMapper(new SimpleKafkaHeaderMapper());

        factory.setConsumerFactory(chatConsumerFactory());
        factory.setBatchListener(true);
        factory.setBatchMessageConverter(converter);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.BATCH);
        factory.getContainerProperties().setMissingTopicsFatal(false);
        factory.setConcurrency(operations.getChatConcurrency());
        factory.setCommonErrorHandler(observedErrorHandler(eventLogs, recoverer));

        return factory;
    }

    private MessagingMessageConverter rawHeaderConverter() {
        MessagingMessageConverter converter = new MessagingMessageConverter();
        converter.setHeaderMapper(new SimpleKafkaHeaderMapper());
        return converter;
    }

    private DefaultErrorHandler observedErrorHandler(KafkaEventLogRetryListener eventLogs, DeadLetterPublishingRecoverer recoverer) {
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(operations.getConsumerRetryDelayMs(), operations.getConsumerRetries()));

        handler.setRetryListeners(eventLogs);

        return handler;
    }

    @Bean("deadLetterPublishingRecoverer")
    public DeadLetterPublishingRecoverer deadLetterRecoverer(@Qualifier("kafkaRecoveryTemplate") KafkaTemplate<String, Object> template) {
        return recoverer(template, false);
    }

    @Bean("pushKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, Notification> pushListenerFactory(
            KafkaEventLogRetryListener logs, @Qualifier("kafkaRecoveryTemplate") KafkaTemplate<String, Object> template) {
        ConcurrentKafkaListenerContainerFactory<String, Notification> factory = notifications(logs, recoverer(template, true));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        return factory;
    }

    private DeadLetterPublishingRecoverer recoverer(KafkaTemplate<String, Object> template, boolean push) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template, (record, error) -> {
            if (!KafkaTopics.SOURCES.contains(record.topic()))
                throw new IllegalArgumentException("Unknown source topic");

            return new TopicPartition(push ? KafkaTopics.PUSH_DLT : record.topic() + ".DLT", -1);
        });

        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(Duration.ofSeconds(15));
        recoverer.setAppendOriginalHeaders(false);
        recoverer.setExceptionHeadersCreator((headers, error, key, names) ->
                headers.add(KafkaHeaders.DLT_EXCEPTION_FQCN, error.getClass().getName().getBytes(StandardCharsets.UTF_8))
        );

        return recoverer;
    }

    @Bean("deadLetterKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, byte[]> deadLetterListenerFactory() {
        Map<String, Object> config = baseConsumerConfig();

        config.put(ConsumerConfig.GROUP_ID_CONFIG, groupId + ".dead-letter-store");
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 50);

        ConcurrentKafkaListenerContainerFactory<String, byte[]> factory = new ConcurrentKafkaListenerContainerFactory<>();

        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new ByteArrayDeserializer()));
        factory.setRecordMessageConverter(rawHeaderConverter());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);

        // A DB outage must never discard the only replayable copy from the DLT archive.
        DefaultErrorHandler archiveErrors = new DefaultErrorHandler(new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS));

        archiveErrors.setClassifications(Map.of(), true);
        factory.setCommonErrorHandler(archiveErrors);

        return factory;
    }
}

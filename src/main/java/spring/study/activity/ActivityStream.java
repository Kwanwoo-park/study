package spring.study.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.*;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.processor.api.ContextualProcessor;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.processor.api.RecordMetadata;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.stereotype.Component;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.kafka.config.KafkaTopics;

import java.time.Duration;
import java.util.Properties;

@Component
@Slf4j
@ConditionalOnProperty(name = "spring.study.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class ActivityStream implements SmartLifecycle {
    private final Properties config = new Properties();
    private final ObjectMapper mapper;
    private final ActivityProjection projection;
    private final DeadLetterPublishingRecoverer recovery;
    private final KafkaOperationsProperties operations;
    private volatile KafkaStreams streams;

    ActivityStream(@Qualifier("kafkaBootstrapServers") String brokers, @Value("${group-id}") String group,
                   ObjectMapper mapper, ActivityProjection projection, DeadLetterPublishingRecoverer recovery,
                   KafkaOperationsProperties operations) {
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, brokers);
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, group + KafkaTopics.STREAM_GROUP);
        config.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, 1000);
        config.put(StreamsConfig.consumerPrefix("auto.offset.reset"), "earliest");
        config.put(StreamsConfig.consumerPrefix("max.poll.records"), 30);
        this.mapper = mapper;
        this.projection = projection;
        this.recovery = recovery;
        this.operations = operations;
    }

    Topology topology() {
        StreamsBuilder builder = new StreamsBuilder();
        // The durable store is MySQL: the event id and its effects commit together before the offset.
        builder.stream(KafkaTopics.ACTIVITY, Consumed.with(Serdes.String(), Serdes.ByteArray()))
                .process(() -> new ContextualProcessor<String, byte[], Void, Void>() {
                    @Override
                    public void process(Record<String, byte[]> record) {
                        RecordMetadata meta = context().recordMetadata().orElseThrow();
                        for (int attempt = 0; ; attempt++) {
                            try {
                                Activity event = mapper.readValue(record.value(), Activity.class);
                                projection.accept(event, meta.offset(), false);
                                return;
                            } catch (Exception error) {
                                if (error instanceof java.io.IOException || attempt >= operations.getConsumerRetries()) {
                                    ConsumerRecord<String, byte[]> failed = new ConsumerRecord<>(meta.topic(),
                                            meta.partition(), meta.offset(),
                                            record.timestamp(),org.apache.kafka.common.record.TimestampType.CREATE_TIME,
                                            -1,-1,record.key(),record.value(),new org.apache.kafka.common.header.internals.RecordHeaders(),
                                            java.util.Optional.empty());
                                    record.headers().forEach(failed.headers()::add);
                                    recovery.accept(failed, error);
                                    return;
                                }
                                try {
                                    Thread.sleep(operations.getConsumerRetryDelayMs());
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException(interrupted);
                                }
                            }
                        }
                    }
                });
        return builder.build();
    }

    @Override public synchronized void start() {
        if (streams != null) return;
        KafkaStreams client = new KafkaStreams(topology(), config);
        client.setStateListener((next, old) -> {
            if (next == KafkaStreams.State.ERROR) log.error("Activity stream stopped; check broker and restart");
        });
        client.start();
        streams = client;
    }

    @Override public synchronized void stop() {
        if (streams != null) streams.close(Duration.ofSeconds(15));
        streams = null;
    }

    @Override public boolean isRunning() {
        return streams != null && streams.state().isRunningOrRebalancing();
    }
}

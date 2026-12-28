package spring.study.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import spring.study.kafka.config.KafkaTopics;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

@Component
@Slf4j
public class ActivityReplay {
    public record Status(String state, long scanned, long restored, long indexed, long failed) {}
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final String brokers;
    private final String group;
    private final ObjectMapper mapper;
    private final ActivityProjection projection;
    private final PostIndex index;
    private volatile Status status = new Status("IDLE",0,0,0,0);

    ActivityReplay(@Qualifier("kafkaBootstrapServers") String brokers,
                   @org.springframework.beans.factory.annotation.Value("${group-id}") String group, ObjectMapper mapper,
                   ActivityProjection projection, PostIndex index) {
        this.brokers = brokers;
        this.group = group + KafkaTopics.STREAM_GROUP;
        this.mapper = mapper;
        this.projection = projection;
        this.index = index;
    }

    public Status status() { return status; }

    public synchronized boolean start(long admin) {
        if ("RUNNING".equals(status.state())) return false;
        status = new Status("RUNNING",0,0,0,0);
        worker.submit(() -> restore(admin));
        return true;
    }

    // Manual assignment and fixed high watermarks: no group joins, production offset changes or writes to Kafka.
    private void restore(long admin) {
        long scanned = 0, restored = 0, indexed = 0, failed = 0;
        String outcome;
        log.info("Activity recovery started by administrator {}", admin);
        try (Admin adminClient = Admin.create(Map.of("bootstrap.servers",brokers,
                     "request.timeout.ms",10000,"default.api.timeout.ms",15000));
             KafkaConsumer<String, byte[]> reader = new KafkaConsumer<>(
                     Map.of("bootstrap.servers",brokers,"enable.auto.commit",false,
                "allow.auto.create.topics",false,"request.timeout.ms",10000,"default.api.timeout.ms",15000,"auto.offset.reset","none"),
                new StringDeserializer(),new ByteArrayDeserializer())) {
            List<TopicPartition> partitions = reader.partitionsFor(KafkaTopics.ACTIVITY).stream()
                    .map(p -> new TopicPartition(p.topic(),p.partition())).toList();
            if (partitions.isEmpty()) throw new IllegalStateException("Missing activity topic");
            reader.assign(partitions);
            // Never project a queued live alert as a historical event before the stream commits it.
            Map<TopicPartition, OffsetAndMetadata> committed = adminClient.listConsumerGroupOffsets(group)
                    .partitionsToOffsetAndMetadata().get(15,TimeUnit.SECONDS);
            HashMap<TopicPartition, Long> ends = new HashMap<>(reader.endOffsets(partitions));
            ends.replaceAll((tp,end) -> committed.containsKey(tp) ? Math.min(end,committed.get(tp).offset()) : 0L);
            reader.beginningOffsets(partitions).forEach((tp,start) -> reader.seek(tp,start));
            int idle = 0;
            while (partitions.stream().anyMatch(tp -> reader.position(tp)<ends.get(tp))) {
                ConsumerRecords<String, byte[]> records = reader.poll(Duration.ofSeconds(1));
                if (records.isEmpty() && ++idle > 30) throw new IllegalStateException("Replay stalled");
                for (ConsumerRecord<String, byte[]> record : records) {
                    idle = 0;
                    if (record.offset() >= ends.get(new TopicPartition(record.topic(),record.partition()))) continue;
                    scanned++;
                    try {
                        Activity activity = mapper.readValue(record.value(),Activity.class);
                        if (projection.accept(activity,record.offset(),true)) restored++;
                    } catch (java.io.IOException | IllegalArgumentException invalid) {
                        failed++;
                    }
                }
                status = new Status("RUNNING",scanned,restored,indexed,failed);
            }
            long cursor = 0;
            while (true) {
                List<Long> ids = index.page(cursor);
                if (ids.isEmpty()) break;
                for (long id : ids) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    index.refresh(id);
                    indexed++;
                    cursor = id;
                }
                status = new Status("RUNNING",scanned,restored,indexed,failed);
            }
            outcome = failed == 0 ? "DONE" : "PARTIAL";
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            outcome = "FAILED";
            log.warn("Activity recovery failed: {}", failure.getClass().getSimpleName());
        }
        // Keep RUNNING until both Kafka clients close, since closing can still fail.
        Status result = new Status(outcome, scanned, restored, indexed, failed);
        status = result;
        log.info("Activity recovery finished by administrator {}: {}", admin, result);
    }

    @PreDestroy
    void stop() { worker.shutdownNow(); }
}

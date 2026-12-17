package spring.study.kafka.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Entity
@Table(name = "kafka_outbox_event", indexes = {
        @Index(name = "idx_kafka_outbox_dispatch", columnList = "dead_lettered,next_attempt_at,id"),
        @Index(name = "idx_outbox_stream", columnList = "topic,event_key,dead_lettered,id")
})
@NoArgsConstructor
public class KafkaOutboxEvent {
    private static final int MAX_ATTEMPT_COUNT = 10;
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration FIRST_RETRY = Duration.ofSeconds(5);
    private static final Duration MAX_RETRY = Duration.ofMinutes(30);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(name = "event_key", length = 255)
    private String eventKey;

    @Column(name = "payload_type", nullable = false, length = 30)
    private String payloadType;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    @Column(name = "trace_id", length = 36)
    private String traceId;

    @Column(name = "dispatch_token", length = 36)
    private String dispatchToken;

    @Column(name = "dead_lettered", nullable = false)
    private boolean deadLettered;

    @Builder
    public KafkaOutboxEvent(String topic, String eventKey, KafkaOutboxPayloadType payloadType, String payload, String traceId) {
        this.traceId = traceId != null ? traceId : UUID.randomUUID().toString();
        this.topic = topic;
        this.eventKey = eventKey;
        this.payloadType = payloadType.name();
        this.payload = payload;
        this.createdAt = LocalDateTime.now();
        this.nextAttemptAt = createdAt;
    }

    public KafkaOutboxPayloadType resolvedPayloadType() {
        return KafkaOutboxPayloadType.valueOf(payloadType);
    }

    public boolean claim(LocalDateTime now) {
        if (deadLettered || (nextAttemptAt != null && nextAttemptAt.isAfter(now))) return false;
        dispatchToken = UUID.randomUUID().toString();
        nextAttemptAt = now.plus(LEASE);
        return true;
    }

    public void scheduleFailure(String error, LocalDateTime now) {
        Duration delay = FIRST_RETRY.multipliedBy(1L << Math.min(attemptCount, MAX_ATTEMPT_COUNT));
        recordFailure(error, now.plus(delay.compareTo(MAX_RETRY) < 0 ? delay : MAX_RETRY));
    }

    public void recordFailure(String error, LocalDateTime retryAt) {
        dispatchToken = null;
        attemptCount++;
        lastError = error == null ? "unknown error" : error.substring(0, Math.min(error.length(), 1000));
        deadLettered = attemptCount >= MAX_ATTEMPT_COUNT;
        nextAttemptAt = deadLettered ? null : retryAt;
    }

    public void requeue(LocalDateTime now) {
        dispatchToken = null;
        attemptCount = 0;
        lastError = null;
        deadLettered = false;
        nextAttemptAt = now;
    }
}

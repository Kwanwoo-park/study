package spring.study.kafka.dto;

import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;

import java.time.LocalDateTime;

/** Immutable snapshot passed to Kafka after the claim transaction has ended. */
public record KafkaOutboxClaim(long id, String token, String topic, String key, String payloadType, String payload, int attempt, LocalDateTime expiresAt, String traceId) {
    public static KafkaOutboxClaim from(KafkaOutboxEvent row) {
        return new KafkaOutboxClaim(row.getId(), row.getDispatchToken(), row.getTopic(), row.getEventKey(),
                row.getPayloadType(), row.getPayload(), row.getAttemptCount() + 1, row.getNextAttemptAt(), row.getTraceId());
    }

    public KafkaOutboxPayloadType type() {
        // Decode here, not in the transaction: a bad legacy type is an event failure.
        return KafkaOutboxPayloadType.valueOf(payloadType);
    }
}

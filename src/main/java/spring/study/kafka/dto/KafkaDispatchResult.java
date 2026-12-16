package spring.study.kafka.dto;

import java.time.LocalDateTime;

public record KafkaDispatchResult(int processedCount, Next next, LocalDateTime retryAt) {
    public enum Next { WAIT, DRAIN, PAUSE }

    public static KafkaDispatchResult waiting(LocalDateTime nextWakeup) {
        return new KafkaDispatchResult(0, Next.WAIT, nextWakeup);
    }

    public static KafkaDispatchResult drain(int processed) {
        return new KafkaDispatchResult(processed, Next.DRAIN, null);
    }

    public static KafkaDispatchResult failed(int processed, LocalDateTime retryAt) {
        return new KafkaDispatchResult(processed, Next.PAUSE, retryAt);
    }

    public boolean failed() {
        return next == Next.PAUSE;
    }
}

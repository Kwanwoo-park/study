package spring.study.kafka.component;

import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.kafka.config.KafkaTopics;

import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class KafkaEventHeaders {
    private KafkaEventHeaders() {}

    static void write(Headers headers, long outboxId, String traceId) {
        headers.add(KafkaTopics.EVENT_ID_HEADER, ("outbox-" + outboxId).getBytes(StandardCharsets.UTF_8));
        if (traceId != null) headers.add(KafkaTopics.TRACE_HEADER, traceId.getBytes(StandardCharsets.US_ASCII));
    }

    static String eventId(Headers headers) {
        Header header = headers.lastHeader(KafkaTopics.EVENT_ID_HEADER);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    static String traceId(Headers headers) {
        Header header = headers.lastHeader(KafkaTopics.TRACE_HEADER);
        return header == null ? null : parse(header.value());
    }

    // saveBatch filters records but keeps the original DTOs. Indices no longer match after filtering.
    static Map<ChatMessageRequestDto, String> chatTraces(List<ChatMessageRequestDto> messages, List<Map<String, Object>> headers) {
        if (messages == null || headers == null) return Map.of();
        IdentityHashMap<ChatMessageRequestDto, String> result = new IdentityHashMap<>();
        int count = Math.min(messages.size(), headers.size());
        for (int i = 0; i < count; i++) {
            Map<String, Object> record = headers.get(i);
            if (record == null) continue;
            String id = parse(record.get(KafkaTopics.TRACE_HEADER));
            if (id != null) result.put(messages.get(i), id);
        }
        return result;
    }

    private static String parse(Object raw) {
        if (!(raw instanceof byte[] bytes) || bytes.length != 36) return null;
        String id = new String(bytes, StandardCharsets.US_ASCII);
        try {
            return UUID.fromString(id).toString().equals(id) ? id : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}

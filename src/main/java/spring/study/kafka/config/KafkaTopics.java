package spring.study.kafka.config;

import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.notification.entity.Notification;
import java.util.List;

public final class KafkaTopics {
    public static final String CHAT = "topic";
    public static final String NOTIFICATION = "topic2";
    public static final String CHAT_DLT = "topic.DLT";
    public static final String NOTIFICATION_DLT = "topic2.DLT";
    public static final String PUSH_DLT = "topic2.push.DLT";
    public static final String REPLAY_CHANNEL = "study-replay-channel";
    public static final String SPLIT_DELIVERY = "study-notification-v2";
    public static final String ACTIVITY = "study.activity.v1";
    public static final String ACTIVITY_DLT = ACTIVITY + ".DLT";
    public static final String STREAM_GROUP = ".activity-v1";
    public static final String TRACE_HEADER = "study-trace-id";
    public static final String EVENT_ID_HEADER = "kwanwoo-event-id";
    public static final List<String> SOURCES = List.of(CHAT, NOTIFICATION, ACTIVITY);
    public static final List<String> ALL = List.of(CHAT, NOTIFICATION, ACTIVITY, CHAT_DLT, NOTIFICATION_DLT, PUSH_DLT, ACTIVITY_DLT);


    public static String sourceForDlt(String topic) {
        if (CHAT_DLT.equals(topic))
            return CHAT;

        if (ACTIVITY_DLT.equals(topic)) return ACTIVITY;
        if (NOTIFICATION_DLT.equals(topic) || PUSH_DLT.equals(topic))
            return NOTIFICATION;

        throw new IllegalArgumentException("Unknown dead-letter topic");
    }

    public static String payloadClass(String topic) {
        if (ACTIVITY.equals(topic)) return spring.study.activity.Activity.class.getName();
        if (CHAT.equals(topic))
            return ChatMessageRequestDto.class.getName();

        if (NOTIFICATION.equals(topic))
            return Notification.class.getName();

        throw new IllegalArgumentException("Unknown source topic");
    }
}

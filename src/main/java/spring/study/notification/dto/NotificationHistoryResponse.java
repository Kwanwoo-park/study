package spring.study.notification.dto;

import spring.study.notification.entity.Status;

import java.time.LocalDateTime;
import java.util.List;

public record NotificationHistoryResponse(long result, List<NotificationRealtimeEvent> list, boolean hasMore,
                                          LocalDateTime asOf, LocalDateTime nextBeforeTime, Long nextBeforeId, Status nextBeforeStatus,
                                          List<NotificationGroupCount> unreadCounts) {
}

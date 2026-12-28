package spring.study.notification.dto;

import spring.study.notification.entity.Group;
import spring.study.notification.entity.Status;

import java.time.LocalDateTime;

/** Inbox rows are already scoped to the authenticated member. */
public record NotificationItem(Long id, String message, Status readStatus, Group notiGroup, String url,
                               LocalDateTime registerTime, LocalDateTime updateTime,
                               Long commentId, Long replyId, String targetId) {
    public NotificationRealtimeEvent toEvent(Long memberId) {
        return new NotificationRealtimeEvent(id, memberId, message, readStatus.name(), notiGroup.name(), url,
                registerTime, updateTime, commentId, replyId, targetId);
    }
}

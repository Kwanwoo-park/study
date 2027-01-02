package spring.study.notification.dto;

import spring.study.notification.entity.Group;

import java.time.LocalDateTime;

public record NotificationGroupCount(Group group, long count, LocalDateTime latestTime) {
}

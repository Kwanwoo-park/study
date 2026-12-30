package spring.study.admin.dto;

import java.time.LocalDateTime;

public record PendingIncidentSummary(Long id, int httpStatus, String requestMethod, String requestPath,
                                     LocalDateTime occurredAt, long occurrenceCount) {}

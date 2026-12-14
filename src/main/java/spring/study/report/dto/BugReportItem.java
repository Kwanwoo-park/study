package spring.study.report.dto;

import java.time.LocalDateTime;

public record BugReportItem(Long id, String title, String screen, String description,
                            LocalDateTime submittedAt, Long reporterId, String reporterName) {}

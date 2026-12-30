package spring.study.report.dto;

import spring.study.report.entity.ReportReason;
import spring.study.report.entity.ReportTargetType;

import java.time.LocalDateTime;

public record PendingReportSummary(Long id, ReportTargetType targetType, ReportReason reason, LocalDateTime registerTime) {}

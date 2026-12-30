package spring.study.admin.dto;

public record SystemProcessRow(long pid, String name, long memoryBytes, Double cpuPercent) {}

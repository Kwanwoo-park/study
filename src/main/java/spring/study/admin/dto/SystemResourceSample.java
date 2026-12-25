package spring.study.admin.dto;

public record SystemResourceSample(long sampledAt, Double cpuPercent, Double processPercent,
                                   Double memoryPercent, Double diskPercent, Double heapPercent) {
}

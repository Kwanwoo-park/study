package spring.study.admin.dto;

import java.util.List;

public record RedisOverview(long sampledAt, Double pingMillis, RedisStats stats, List<Point> history) {
    public enum Target { SERVICE, MEMO }

    public record Point(long sampledAt, Long usedBytes, Long opsPerSecond) {}
}

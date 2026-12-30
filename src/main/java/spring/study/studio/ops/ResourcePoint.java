package spring.study.studio.ops;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;

import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.Function;

@Entity
@Getter
@Table(name = "resource_point", indexes = @Index(name = "idx_resource_sample", columnList = "sampled_at"))
public class ResourcePoint {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(name = "sampled_at", nullable = false) long sampledAt;
    @Column(nullable = false, length = 96) String deployment;
    int samples;
    boolean hourly;
    Double cpu;
    Long usedBytes;
    Long swapBytes;
    Long rssBytes;
    Long heapBytes;
    Long nonHeapBytes;
    Long redisBytes;
    Long kafkaBytes;
    Long sockets;
    @JsonIgnore
    @Column(name = "peak_online")
    Integer peakOnline;
    long gcCount;
    long gcMillis;

    static ResourcePoint hourly(List<ResourcePoint> rows) {
        ResourcePoint p = new ResourcePoint();
        p.sampledAt = rows.get(0).sampledAt;
        p.deployment = rows.get(0).deployment;
        p.hourly = true;
        p.samples = rows.size();
        p.cpu = average(rows, ResourcePoint::getCpu);
        p.usedBytes = mean(rows, ResourcePoint::getUsedBytes);
        p.swapBytes = mean(rows, ResourcePoint::getSwapBytes);
        p.rssBytes = mean(rows, ResourcePoint::getRssBytes);
        p.heapBytes = mean(rows, ResourcePoint::getHeapBytes);
        p.nonHeapBytes = mean(rows, ResourcePoint::getNonHeapBytes);
        p.redisBytes = mean(rows, ResourcePoint::getRedisBytes);
        p.kafkaBytes = mean(rows, ResourcePoint::getKafkaBytes);
        p.sockets = mean(rows, ResourcePoint::getSockets);
        p.peakOnline = rows.stream().map(ResourcePoint::getPeakOnline).filter(Objects::nonNull)
                .max(Integer::compareTo).orElse(null);
        p.gcCount = rows.stream().mapToLong(ResourcePoint::getGcCount).sum();
        p.gcMillis = rows.stream().mapToLong(ResourcePoint::getGcMillis).sum();
        return p;
    }

    private static Long mean(List<ResourcePoint> rows, Function<ResourcePoint, Long> value) {
        Double avg = average(rows, value);
        return avg == null ? null : Math.round(avg);
    }

    private static Double average(List<ResourcePoint> rows, Function<ResourcePoint, ? extends Number> value) {
        OptionalDouble avg = rows.stream().map(value).filter(Objects::nonNull).mapToDouble(Number::doubleValue).average();
        return avg.isPresent() ? avg.getAsDouble() : null;
    }
}

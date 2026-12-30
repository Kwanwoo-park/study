package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.component.*;
import spring.study.admin.dto.DeploymentInfo;
import spring.study.common.service.OnlineUserService;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
public class ResourceRecorder {
    private final ResourceHistory history;
    private final DeploymentMetadata deployment;
    private final SystemResourceMonitor system;
    private final RedisMonitor redis;
    private final ChatConnections connections;
    private final OnlineUserService onlineUsers;
    @Value("${study.metrics.kafka-pid-file:}")
    private String kafkaPidFile;
    private long previousCount;
    private long previousMillis;
    private long previousSample;

    @Scheduled(initialDelay = 45000, fixedDelay = 300000)
    public synchronized void sample() {
        Map<String, Object> data = system.status();
        SystemResourceMonitor.Memory memory = (SystemResourceMonitor.Memory) data.get("memory");
        SystemResourceMonitor.Jvm jvm = (SystemResourceMonitor.Jvm) data.get("jvm");
        DeploymentInfo info = deployment.snapshot();
        ResourcePoint point = new ResourcePoint();
        point.sampledAt = (long) data.get("sampledAt");
        if (point.sampledAt <= previousSample) return;
        point.samples = 1;
        point.deployment = (info.commit().isEmpty() ? "local" : info.commit().substring(0, 8))
                + (info.dirty() ? "*" : "") + " · " + info.startedAt().withNano(0);
        point.cpu = ((SystemResourceMonitor.Cpu) data.get("cpu")).systemPercent();
        point.usedBytes = memory.usedPercent() == null ? null : memory.usedBytes();
        point.swapBytes = memory.swapUsedBytes();
        point.heapBytes = jvm.heapUsedBytes();
        point.nonHeapBytes = jvm.nonHeapUsedBytes();
        point.redisBytes = (Long) redis.memorySnapshot().get("usedBytes");
        point.rssBytes = rss(ProcessHandle.current().pid());
        point.kafkaBytes = kafkaRss();
        point.sockets = (long) connections.count();
        try {
            point.peakOnline = onlineUsers.countOnline();
        } catch (DataAccessException unavailable) {
            // Preserve the rest of the resource sample if the shared presence store is unavailable.
            point.peakOnline = null;
        }
        point.gcCount = Math.max(0, jvm.gcCount() - previousCount);
        point.gcMillis = Math.max(0, jvm.gcMillis() - previousMillis);
        history.append(point);
        previousCount = jvm.gcCount();
        previousMillis = jvm.gcMillis();
        previousSample = point.sampledAt;
    }

    @Scheduled(initialDelay = 90000, fixedDelay = 3600000)
    public void compact() {
        history.compact(System.currentTimeMillis());
    }

    private Long kafkaRss() {
        if (kafkaPidFile.isBlank()) return null;
        try (BufferedReader reader = Files.newBufferedReader(Path.of(kafkaPidFile))) {
            long pid = Long.parseLong(reader.readLine().strip());
            return pid > 0 ? rss(pid) : null;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static Long rss(long pid) {
        try (Stream<String> lines = Files.lines(Path.of("/proc", Long.toString(pid), "status"))) {
            return lines.filter(line -> line.startsWith("VmRSS:")).findFirst()
                    .map(line -> Long.parseLong(line.split("\\s+")[1]) * 1024L).orElse(null);
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }
}

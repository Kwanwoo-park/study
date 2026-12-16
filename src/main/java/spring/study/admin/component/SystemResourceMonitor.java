package spring.study.admin.component;

import com.sun.management.OperatingSystemMXBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.dto.SystemResourceSample;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class SystemResourceMonitor {
    private static final long SAMPLE_INTERVAL_MILLIS = 30_000;
    private static final long HISTORY_DURATION_MILLIS = 30 * 60_000L;
    private static final int MAX_SAMPLES = (int) (HISTORY_DURATION_MILLIS / SAMPLE_INTERVAL_MILLIS) + 1;

    public record Cpu(Double systemPercent, Double processPercent, int cores) {}
    public record Memory(String basis, long availableBytes, Long cacheBytes, Long swapUsedBytes, long swapTotalBytes, long usedBytes, long totalBytes, Double usedPercent) {}
    public record Disk(long totalBytes, long usedBytes, Double usedPercent) {}
    public record Jvm(long heapUsedBytes, long heapCommittedBytes, long heapMaxBytes, Double heapUsedPercent, long nonHeapUsedBytes, long gcCount, long gcMillis, long uptimeMillis, String uptime, String startedAt) {}

    private final OperatingSystemMXBean osBean = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
    private final Deque<SystemResourceSample> history = new ArrayDeque<>();
    private Map<String, Object> latest;

    @Scheduled(fixedDelay = SAMPLE_INTERVAL_MILLIS)
    public synchronized void sample() {
        long sampledAt = System.currentTimeMillis();
        var cpu = new Cpu(percent(osBean.getCpuLoad()), percent(osBean.getProcessCpuLoad()), osBean.getAvailableProcessors());
        var memory = memory();
        latest = Map.of("cpu", cpu, "memory", memory, "disk", disk(), "jvm", jvm(), "sampledAt", sampledAt);

        history.removeIf(point -> point.sampledAt() < sampledAt - HISTORY_DURATION_MILLIS || point.sampledAt() > sampledAt);
        if (history.size() == MAX_SAMPLES) history.removeFirst();
        history.addLast(new SystemResourceSample(sampledAt, cpu.systemPercent(), memory.usedPercent()));
    }

    private Memory memory() {
        long total = osBean.getTotalMemorySize();
        Map<String, Long> linux = linuxMemory(total);
        long available = linux.isEmpty() ? osBean.getFreeMemorySize() : linux.get("MemAvailable");
        boolean valid = total > 0 && available >= 0 && available <= total;
        long used = valid ? total - available : 0;
        long swapTotal = linux.getOrDefault("SwapTotal", osBean.getTotalSwapSpaceSize());
        long swapFree = linux.getOrDefault("SwapFree", osBean.getFreeSwapSpaceSize());
        Long swapUsed = swapTotal >= swapFree && swapFree >= 0 ? swapTotal - swapFree : null;
        return new Memory(linux.isEmpty() ? "free" : "available", available, linux.get("Cached"), swapUsed,
                swapTotal, used, total, valid ? percent((double) used / total) : null);
    }

    private Disk disk() {
        File root = new File("/");
        long total = root.getTotalSpace();
        long used = total - root.getFreeSpace();
        return new Disk(total, used, total > 0 ? percent((double) used / total) : 0D);
    }

    private Jvm jvm() {
        var runtime = ManagementFactory.getRuntimeMXBean();
        var memory = ManagementFactory.getMemoryMXBean();
        var heap = memory.getHeapMemoryUsage();
        var uptime = Duration.ofMillis(runtime.getUptime());
        var started = LocalDateTime.ofInstant(Instant.ofEpochMilli(runtime.getStartTime()), ZoneId.systemDefault());
        long collections = 0, collectionMillis = 0;
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            collections += Math.max(0, collector.getCollectionCount());
            collectionMillis += Math.max(0, collector.getCollectionTime());
        }
        long max = heap.getMax() > 0 ? heap.getMax() : Runtime.getRuntime().maxMemory();
        return new Jvm(heap.getUsed(), heap.getCommitted(), max, percent((double) heap.getUsed() / max),
                memory.getNonHeapMemoryUsage().getUsed(), collections, collectionMillis,
                uptime.toMillis(), formatUptime(uptime), started.toString());
    }

    private String formatUptime(Duration duration) {
        String days = duration.toDays() > 0 ? duration.toDays() + "일 " : "";
        String hours = duration.toHours() > 0 ? duration.toHoursPart() + "시간 " : "";
        return days + hours + duration.toMinutesPart() + "분";
    }

    public synchronized Map<String, Object> status() {
        if (latest == null) sample();

        Map<String, Object> status = new HashMap<>(latest);
        status.put("resourceHistory", List.copyOf(history));
        return status;
    }

    private Map<String, Long> linuxMemory(long total) {
        Path file = Path.of("/proc/meminfo");
        try {
            if (Files.isReadable(file)) return parseMemory(Files.readAllLines(file), total);
        } catch (IOException | SecurityException ignored) {
            // Non-Linux and restricted hosts use the JVM counters.
        }
        return Map.of();
    }

    static Map<String, Long> parseMemory(List<String> lines, long total) {
        Map<String, Long> values = new HashMap<>();
        try {
            for (String line : lines) {
                String[] fields = line.split(":?\\s+");
                if (fields.length == 3 && fields[2].equals("kB"))
                    values.put(fields[0], Math.multiplyExact(Long.parseLong(fields[1]), 1024L));
            }
        } catch (ArithmeticException | NumberFormatException invalid) {
            return Map.of();
        }
        // /proc can describe the host while the JVM is limited to a smaller container.
        long available = values.getOrDefault("MemAvailable", -1L);
        if (values.getOrDefault("MemTotal", -1L) != total || available < 0 || available > total) return Map.of();
        return values;
    }

    private Double percent(double ratio) {
        if (!Double.isFinite(ratio) || ratio < 0 || ratio > 1) return null;
        return Math.round(ratio * 1000D) / 10D;
    }
}

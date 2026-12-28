package spring.study.admin.component;

import com.sun.management.OperatingSystemMXBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.dto.SystemResourceSample;

import java.io.File;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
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
    private static final long SAMPLE_INTERVAL_MILLIS = 1_000;
    private static final long SUMMARY_INTERVAL_MILLIS = 30_000;
    private static final int HISTORY_INTERVALS = 60;

    public record Cpu(Double systemPercent, Double processPercent, int cores) {}
    public record Memory(String basis, long availableBytes, Long cacheBytes, Long swapUsedBytes, long swapTotalBytes, long usedBytes, long totalBytes, Double usedPercent) {}
    public record Disk(long totalBytes, long usedBytes, Double usedPercent) {}
    public record Jvm(long heapUsedBytes, long heapCommittedBytes, long heapMaxBytes, Double heapUsedPercent,
                      long nonHeapUsedBytes, long gcCount, long gcMillis, int threads, long uptimeMillis,
                      String uptime, String startedAt) {}

    private final OperatingSystemMXBean osBean = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
    private final Deque<SystemResourceSample> recent = new ArrayDeque<>();
    private final Deque<SystemResourceSample> history = new ArrayDeque<>();
    private Map<String, Object> latest;

    @Scheduled(fixedDelay = SAMPLE_INTERVAL_MILLIS)
    public synchronized void sample() {
        long sampledAt = System.currentTimeMillis();
        Cpu cpu = new Cpu(percent(osBean.getCpuLoad()), percent(osBean.getProcessCpuLoad()), osBean.getAvailableProcessors());
        Memory memory = memory();
        Disk disk = disk();
        Jvm jvm = jvm();
        latest = Map.of("cpu", cpu, "memory", memory, "disk", disk, "jvm", jvm, "sampledAt", sampledAt);

        SystemResourceSample point = new SystemResourceSample(sampledAt, cpu.systemPercent(), cpu.processPercent(),
                memory.usedPercent(), disk.usedPercent(), jvm.heapUsedPercent());
        append(recent, point, SAMPLE_INTERVAL_MILLIS);
        append(history, point, SUMMARY_INTERVAL_MILLIS);
    }

    // Keep the latest actual reading in each interval, including manual samples.
    static void append(Deque<SystemResourceSample> points, SystemResourceSample point, long interval) {
        long now = point.sampledAt();
        if (!points.isEmpty() && points.getLast().sampledAt() > now) points.clear();
        while (!points.isEmpty() && points.getFirst().sampledAt() < now - HISTORY_INTERVALS * interval) {
            points.removeFirst();
        }
        if (!points.isEmpty() && points.getLast().sampledAt() / interval == now / interval) points.removeLast();
        points.addLast(point);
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
        return new Disk(total, used, total > 0 ? percent((double) used / total) : null);
    }

    private Jvm jvm() {
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = memory.getHeapMemoryUsage();
        Duration uptime = Duration.ofMillis(runtime.getUptime());
        LocalDateTime started = LocalDateTime.ofInstant(Instant.ofEpochMilli(runtime.getStartTime()), ZoneId.systemDefault());
        long collections = 0, collectionMillis = 0;
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            collections += Math.max(0, collector.getCollectionCount());
            collectionMillis += Math.max(0, collector.getCollectionTime());
        }
        long max = heap.getMax() > 0 ? heap.getMax() : Runtime.getRuntime().maxMemory();
        return new Jvm(heap.getUsed(), heap.getCommitted(), max, percent((double) heap.getUsed() / max),
                memory.getNonHeapMemoryUsage().getUsed(), collections, collectionMillis,
                ManagementFactory.getThreadMXBean().getThreadCount(), uptime.toMillis(), formatUptime(uptime), started.toString());
    }

    private String formatUptime(Duration duration) {
        String days = duration.toDays() > 0 ? duration.toDays() + "일 " : "";
        String hours = duration.toHours() > 0 ? duration.toHoursPart() + "시간 " : "";
        return days + hours + duration.toMinutesPart() + "분";
    }

    public synchronized Map<String, Object> status() {
        Map<String, Object> status = performance(null);
        status.put("resourceHistory", List.copyOf(history));
        return status;
    }

    public synchronized Map<String, Object> performance(Long since) {
        if (latest == null) sample();
        Map<String, Object> status = new HashMap<>(latest);
        // A restart, a different instance or a long pause requires a new baseline.
        if (since != null && recent.stream().anyMatch(point -> point.sampledAt() == since)) {
            status.put("since", since);
            status.put("recentHistory", recent.stream().filter(point -> point.sampledAt() > since).toList());
        } else {
            status.put("recentHistory", List.copyOf(recent));
        }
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

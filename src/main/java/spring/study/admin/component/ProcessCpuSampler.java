package spring.study.admin.component;

import spring.study.admin.dto.SystemProcessRow;
import spring.study.admin.dto.SystemProcessSnapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Keeps one baseline per server, shared by all administrators and sort orders. */
public final class ProcessCpuSampler {
    private static final int LIMIT = 100;
    private static final long MIN_INTERVAL = TimeUnit.SECONDS.toNanos(1);
    private static final long MAX_INTERVAL = TimeUnit.SECONDS.toNanos(15);
    private static final Comparator<SystemProcessRow> MEMORY = Comparator.comparingLong(SystemProcessRow::memoryBytes)
            .reversed().thenComparingLong(SystemProcessRow::pid);
    private static final Comparator<SystemProcessRow> CPU = Comparator
            .comparing(SystemProcessRow::cpuPercent, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(MEMORY);

    record Reading(long pid, String name, long memoryBytes, Instant startedAt, Duration cpuTime) {}

    private Map<Long, Reading> previous = Map.of();
    private long previousNanos;
    private SystemProcessSnapshot byMemory;
    private SystemProcessSnapshot byCpu;

    public synchronized SystemProcessSnapshot sample(String sort) {
        return sample(sort, System.nanoTime(), Runtime.getRuntime().availableProcessors(), SystemProcessReader::read);
    }

    SystemProcessSnapshot sample(String sort, long nowNanos, int cores, Supplier<List<Reading>> read) {
        long elapsed = nowNanos - previousNanos;
        boolean comparable = byMemory != null && byMemory.cores() == cores && elapsed >= 0;
        if (!comparable || elapsed >= MIN_INTERVAL) {
            long window = comparable && elapsed <= MAX_INTERVAL ? elapsed : 0;
            List<Reading> readings = read.get();
            Map<Long, Reading> next = new HashMap<>();
            List<SystemProcessRow> rows = new ArrayList<>(readings.size());
            for (Reading reading : readings) {
                Double percent = usage(previous.get(reading.pid()), reading, window, cores);
                rows.add(new SystemProcessRow(reading.pid(), reading.name(), reading.memoryBytes(), percent));
                next.put(reading.pid(), reading);
            }
            long sampledAt = System.currentTimeMillis();
            long windowMillis = TimeUnit.NANOSECONDS.toMillis(window);
            // Rank the full process list before limiting each view independently.
            byMemory = new SystemProcessSnapshot(rows.size(), rows.stream().sorted(MEMORY).limit(LIMIT).toList(),
                    sampledAt, windowMillis, cores);
            byCpu = new SystemProcessSnapshot(rows.size(), rows.stream().sorted(CPU).limit(LIMIT).toList(),
                    sampledAt, windowMillis, cores);
            previous = next;
            previousNanos = nowNanos;
        }
        return "cpu".equals(sort) ? byCpu : byMemory;
    }

    private static Double usage(Reading before, Reading now, long elapsed, int cores) {
        // PIDs can be reused. A missing counter or a new process is different from an idle process.
        if (elapsed == 0 || before == null || now.startedAt() == null || !now.startedAt().equals(before.startedAt())
                || before.cpuTime() == null || now.cpuTime() == null) return null;
        Duration delta = now.cpuTime().minus(before.cpuTime());
        if (delta.isNegative()) return null;
        double share = delta.toNanos() / (elapsed * (double) cores);
        return Math.round(Math.min(share, 1.0) * 1000) / 10.0;
    }
}

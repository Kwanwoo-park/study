package spring.study.admin.component;

import spring.study.admin.component.ProcessCpuSampler.Reading;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

final class SystemProcessReader {
    private static final DateTimeFormatter START = DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss uuuu", Locale.ENGLISH);

    private SystemProcessReader() {}

    static List<Reading> read() {
        // Linux containers may not include ps. Read just the executable name and resident memory.
        if (Files.isReadable(Path.of("/proc/self/status"))) {
            try (Stream<ProcessHandle> processes = ProcessHandle.allProcesses()) {
                return processes.map(handle -> linuxReading(handle, Path.of("/proc", Long.toString(handle.pid()), "status")))
                        .filter(Objects::nonNull).toList();
            }
        }
        return readWithPs();
    }

    static Reading linuxReading(ProcessHandle handle, Path file) {
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String name = null;
            long memoryBytes = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("Name:")) name = line.substring(5).strip();
                if (line.startsWith("VmRSS:")) {
                    memoryBytes = Math.multiplyExact(Long.parseLong(line.substring(6).strip().split("\\s+", 2)[0]), 1024L);
                    break;
                }
            }
            return name == null || name.isBlank() || memoryBytes < 0 ? null : reading(handle, name, memoryBytes);
        } catch (IOException | SecurityException | NumberFormatException | ArithmeticException unavailable) {
            // A process can exit between enumeration and reading its status.
            return null;
        }
    }

    private static Reading reading(ProcessHandle handle, String name, long memoryBytes) {
        try {
            ProcessHandle.Info info = handle.info();
            return new Reading(handle.pid(), name, memoryBytes,
                    info.startInstant().orElse(null), info.totalCpuDuration().orElse(null));
        } catch (SecurityException | UnsupportedOperationException unavailable) {
            return new Reading(handle.pid(), name, memoryBytes, null, null);
        }
    }

    private static List<Reading> readWithPs() {
        Process process = null;
        try {
            // `comm` contains the executable name, never command-line arguments or credentials.
            ProcessBuilder command = new ProcessBuilder("ps", "-eo", "pid=,rss=,time=,lstart=,comm=");
            command.environment().put("LC_ALL", "C");
            command.environment().put("TZ", "UTC");
            process = command.redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process queriedProcess = process;
            CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS).execute(() -> {
                if (queriedProcess.isAlive()) queriedProcess.destroyForcibly();
            });
            List<Reading> rows = new ArrayList<>();
            try (BufferedReader reader = process.inputReader()) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Reading row = parseProcessLine(line);
                    if (row != null && row.pid() != process.pid()) rows.add(row);
                }
            }
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalStateException("프로세스 목록을 조회할 수 없습니다.");
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException("프로세스 목록을 조회할 수 없습니다.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("프로세스 조회가 중단되었습니다.", e);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    static Reading parseProcessLine(String line) {
        // ps on macOS exposes cumulative CPU for processes whose Java counters are unavailable.
        String[] fields = line.strip().split("\\s+", 9);
        if (fields.length != 9) return null;
        try {
            long pid = Long.parseLong(fields[0]);
            long memory = Math.multiplyExact(Long.parseLong(fields[1]), 1024L);
            Path name = Path.of(fields[8]).getFileName();
            if (pid <= 0 || memory < 0 || name == null) return null;
            try {
                String started = String.join(" ", fields[3], fields[4], fields[5], fields[6], fields[7]);
                Instant start = LocalDateTime.parse(started, START).toInstant(ZoneOffset.UTC);
                return new Reading(pid, name.toString(), memory, start, cpuTime(fields[2]));
            } catch (DateTimeException | ArithmeticException | NumberFormatException unavailable) {
                return new Reading(pid, name.toString(), memory, null, null);
            }
        } catch (ArithmeticException | IllegalArgumentException invalid) {
            return null;
        }
    }

    // macOS uses minutes:seconds.hundredths. Other ps variants may prefix hours or days.
    private static Duration cpuTime(String value) {
        String[] parts = value.split(":");
        if (parts.length < 2 || parts.length > 3) return null;
        Duration cpu = Duration.parse("PT" + parts[parts.length - 1] + "S")
                .plusMinutes(Long.parseLong(parts[parts.length - 2]));
        if (parts.length == 2) return cpu;
        String[] hours = parts[0].split("-", 2);
        if (hours.length == 2) cpu = cpu.plusDays(Long.parseLong(hours[0]));
        return cpu.plusHours(Long.parseLong(hours[hours.length - 1]));
    }
}

package spring.study.admin.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import spring.study.admin.dto.SystemProcessRow;
import spring.study.admin.dto.SystemProcessSnapshot;
import spring.study.admin.component.ProcessCpuSampler.Reading;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class ProcessCpuSamplerTest {
    private static final long SECOND = 1_000_000_000L;
    private final ProcessCpuSampler sampler = new ProcessCpuSampler();

    @Test
    void readsLinuxResidentMemoryAndSkipsProcessesThatExited(@TempDir Path directory) throws IOException {
        ProcessHandle handle = ProcessHandle.current();
        Path status = directory.resolve("status");
        assertThat(SystemProcessReader.linuxReading(handle, status)).isNull();
        Files.writeString(status, "Name:\tjava\nState:\tS (sleeping)\nVmSize:\t56789 kB\nVmRSS:\t 1234 kB\n");
        Reading row = SystemProcessReader.linuxReading(handle, status);
        assertThat(row.pid()).isEqualTo(handle.pid());
        assertThat(row.name()).isEqualTo("java");
        assertThat(row.memoryBytes()).isEqualTo(1234 * 1024L);
    }

    @Test
    void parsesMacCpuTimeAndKeepsOnlyTheExecutableName() {
        Reading row = SystemProcessReader.parseProcessLine(
                "  67  320   3:12.52 Mon Dec  7 23:54:22 2026    /Applications/Example App");
        assertThat(row).isEqualTo(new Reading(67, "Example App", 320 * 1024,
                Instant.parse("2026-12-07T23:54:22Z"), Duration.ofMillis(192520)));
        assertThat(SystemProcessReader.parseProcessLine(
                "67 320 - Mon Dec  7 23:54:22 2026 /app/java").cpuTime()).isNull();
        assertThat(SystemProcessReader.parseProcessLine("garbled")).isNull();
    }

    @Test
    void ranksByRecentShareOfAllCoresBeforeLimitingAndReusesSamplesAcrossSorts() {
        List<Reading> baseline = LongStream.rangeClosed(1, 110).mapToObj(pid -> reading(pid, 5000)).toList();
        SystemProcessSnapshot first = sampler.sample("memory", 0, 2, () -> baseline);
        assertThat(first.cpuWindowMillis()).isZero();
        assertThat(first.processes()).hasSize(100).allMatch(row -> row.cpuPercent() == null);

        SystemProcessSnapshot cpu = sampler.sample("cpu", 3 * SECOND, 2, () -> LongStream.rangeClosed(1, 110)
                .mapToObj(pid -> reading(pid, pid == 1 ? 6500 : 5000)).toList());
        assertThat(cpu.totalCount()).isEqualTo(110);
        assertThat(cpu.cpuWindowMillis()).isEqualTo(3000);
        assertThat(cpu.processes()).hasSize(100);
        assertThat(cpu.processes().get(0)).isEqualTo(new SystemProcessRow(1, "test", 1024, 25.0));
        assertThat(cpu.processes().get(1).cpuPercent()).isZero();

        SystemProcessSnapshot memory = sampler.sample("memory", 3 * SECOND + 1, 2, () -> fail("unexpected scan"));
        assertThat(memory.sampledAt()).isEqualTo(cpu.sampledAt());
        assertThat(memory.processes().get(0).pid()).isEqualTo(110);
        assertThat(memory.processes()).noneMatch(row -> row.pid() == 1);
    }

    @Test
    void treatsMissingCountersReusedPidsAndStaleSamplesAsUnknown() {
        sampler.sample("cpu", 0, 1, () -> List.of(reading(1, 1000), reading(2, 1000), reading(3, 1000)));
        SystemProcessSnapshot result = sampler.sample("cpu", SECOND, 1, () -> List.of(
                new Reading(1, "replacement", 1024, Instant.ofEpochSecond(1), Duration.ofMillis(1500)),
                reading(2, 500), new Reading(3, "restricted", 1024, Instant.EPOCH, null), reading(4, 100)));
        assertThat(result.processes()).hasSize(4).allMatch(row -> row.cpuPercent() == null);

        SystemProcessSnapshot resumed = sampler.sample("cpu", 60 * SECOND, 1, () -> List.of(reading(4, 1000)));
        assertThat(resumed.cpuWindowMillis()).isZero();
        assertThat(resumed.processes().get(0).cpuPercent()).isNull();
    }

    private static Reading reading(long pid, long elapsedMillis) {
        return new Reading(pid, "test", pid * 1024, Instant.EPOCH, Duration.ofMillis(elapsedMillis));
    }
}

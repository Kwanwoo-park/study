package spring.study.admin.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import spring.study.admin.dto.SystemResourceSample;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SystemResourceMonitorTest {
    @Test
    void usesAvailableInsteadOfFreeOnlyWhenHostAndJvmLimitsMatch() {
        var lines = List.of("MemTotal:  4096 kB", "MemFree:   128 kB", "MemAvailable:   2048 kB", "Cached: 1024 kB");
        assertThat(SystemResourceMonitor.parseMemory(lines, 4096L * 1024)).containsEntry("MemAvailable", 2048L * 1024);
        assertThat(SystemResourceMonitor.parseMemory(lines, 2048L * 1024)).isEmpty();
        assertThat(SystemResourceMonitor.parseMemory(List.of("MemTotal: 4096 kB"), 4096L * 1024)).isEmpty();
    }

    @Test
    void keepsRecentSamplesAndReportsLatest() {
        SystemResourceMonitor monitor = new SystemResourceMonitor();
        Map<String, Object> first = monitor.status();
        assertThat(monitor.status().get("resourceHistory")).isEqualTo(first.get("resourceHistory"));

        var body = new ObjectMapper().valueToTree(first);
        var jvm = body.required("jvm");
        long committed = jvm.required("heapCommittedBytes").longValue();
        assertThat(committed).isBetween(jvm.required("heapUsedBytes").longValue(), jvm.required("heapMaxBytes").longValue());
        assertThat(body.required("disk").required("totalBytes").longValue()).isNotNegative();
        assertThat(body.required("memory").required("basis").asText()).isIn("free", "available");

        for (int index = 0; index < 65; index++) monitor.sample();

        Map<String, Object> status = monitor.status();
        List<?> history = (List<?>) status.get("resourceHistory");
        assertThat(history).hasSize(61);
        SystemResourceSample latest = (SystemResourceSample) history.get(history.size() - 1);
        assertThat(status.get("sampledAt")).isEqualTo(latest.sampledAt());
        assertThat(((SystemResourceMonitor.Cpu) status.get("cpu")).systemPercent()).isEqualTo(latest.cpuPercent());
        assertThat(((SystemResourceMonitor.Memory) status.get("memory")).usedPercent()).isEqualTo(latest.memoryPercent());
    }
}

package spring.study.admin.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import spring.study.admin.dto.SystemResourceSample;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SystemResourceMonitorTest {
    @Test
    void usesAvailableInsteadOfFreeOnlyWhenHostAndJvmLimitsMatch() {
        List<String> lines = List.of("MemTotal:  4096 kB", "MemFree:   128 kB", "MemAvailable:   2048 kB", "Cached: 1024 kB");
        assertThat(SystemResourceMonitor.parseMemory(lines, 4096L * 1024)).containsEntry("MemAvailable", 2048L * 1024);
        assertThat(SystemResourceMonitor.parseMemory(lines, 2048L * 1024)).isEmpty();
        assertThat(SystemResourceMonitor.parseMemory(List.of("MemTotal: 4096 kB"), 4096L * 1024)).isEmpty();
    }

    @Test
    void keepsRecentSamplesAndReportsLatest() {
        SystemResourceMonitor monitor = new SystemResourceMonitor();
        Map<String, Object> first = monitor.status();
        assertThat(monitor.status().get("resourceHistory")).isEqualTo(first.get("resourceHistory"));

        JsonNode body = new ObjectMapper().valueToTree(first);
        JsonNode jvm = body.required("jvm");
        long committed = jvm.required("heapCommittedBytes").longValue();
        assertThat(committed).isBetween(jvm.required("heapUsedBytes").longValue(), jvm.required("heapMaxBytes").longValue());
        assertThat(body.required("disk").required("totalBytes").longValue()).isNotNegative();
        assertThat(body.required("memory").required("basis").asText()).isIn("free", "available");

        Map<String, Object> status = monitor.status();
        List<?> history = (List<?>) status.get("resourceHistory");
        assertThat(history).hasSize(1);
        assertThat(status.get("recentHistory")).isEqualTo(history);
        SystemResourceSample latest = (SystemResourceSample) history.get(history.size() - 1);
        assertThat(status.get("sampledAt")).isEqualTo(latest.sampledAt());
        assertThat(((SystemResourceMonitor.Cpu) status.get("cpu")).systemPercent()).isEqualTo(latest.cpuPercent());
        assertThat(((SystemResourceMonitor.Cpu) status.get("cpu")).processPercent()).isEqualTo(latest.processPercent());
        assertThat(((SystemResourceMonitor.Memory) status.get("memory")).usedPercent()).isEqualTo(latest.memoryPercent());
        assertThat(((SystemResourceMonitor.Disk) status.get("disk")).usedPercent()).isEqualTo(latest.diskPercent());
        assertThat(((SystemResourceMonitor.Jvm) status.get("jvm")).heapUsedPercent()).isEqualTo(latest.heapPercent());
        assertThat(jvm.required("threads").intValue()).isPositive();
        assertThat(monitor.performance(latest.sampledAt())).containsEntry("since", latest.sampledAt())
                .containsEntry("recentHistory", List.of()).doesNotContainKey("resourceHistory");
        assertThat(monitor.performance(42L)).doesNotContainKey("since").containsEntry("recentHistory", history);
    }

    @Test
    void retainsRealSamplesInOneSecondAndThirtySecondBuckets() {
        ArrayDeque<SystemResourceSample> recent = new ArrayDeque<>();
        ArrayDeque<SystemResourceSample> history = new ArrayDeque<>();
        for (long time = 0; time <= 1_830_000; time += 1_000) {
            SystemResourceSample point = new SystemResourceSample(time, 45D, null, 50D, 60D, 30D);
            SystemResourceMonitor.append(recent, point, 1_000);
            SystemResourceMonitor.append(history, point, 30_000);
        }
        assertThat(recent).hasSize(61);
        assertThat(recent.getFirst().sampledAt()).isEqualTo(1_770_000);
        assertThat(history).hasSize(61);
        assertThat(history.getFirst().sampledAt()).isEqualTo(59_000);
        SystemResourceSample manual = new SystemResourceSample(1_830_500, null, null, 40D, null, null);
        SystemResourceMonitor.append(recent, manual, 1_000);
        assertThat(recent).hasSize(60).endsWith(manual);
        SystemResourceSample earlier = new SystemResourceSample(10, null, null, null, null, null);
        SystemResourceMonitor.append(recent, earlier, 1_000);
        assertThat(recent).containsExactly(earlier);
    }
}

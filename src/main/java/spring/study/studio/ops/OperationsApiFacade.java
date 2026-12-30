package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import spring.study.admin.component.ApiMetrics;
import spring.study.admin.service.SystemIncidentService;
import spring.study.chat.client.ChatDevices;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.SearchScope;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OperationsApiFacade {
    private static final int BUILD_LIMIT = 15;
    private static final int SIZE_LIMIT = 72;
    private static final int AUDIT_LIMIT = 100;

    private final OpsStore store;
    private final Maintenance maintenance;
    private final OpsControls controls;
    private final OpsMonitor monitor;
    private final ApiMetrics metrics;
    private final JobMonitor jobs;
    private final SystemIncidentService incidents;
    private final ChatDevices chatClients;
    private final UsageStatistics usageStatistics;

    public record Overview(LocalDateTime at, OpsMonitor.AlertSample sample, long unacknowledged,
                           int recentFailures, long failedJobs, Map<String, Boolean> flags, Maintenance.Plan maintenance) {}
    public record Size(LocalDateTime at, long amount) {}
    public record Performance(LocalDateTime at, List<ApiMetrics.Row> routes, List<SearchScope.Timing> search,
                              List<OpsStore.Event> builds, List<Size> sizes, OpsMonitor.Pool pool, List<OpsMonitor.Slow> slow) {}
    public record Usage(OpsStore.Audience audience, Map<String, Object> chatClients, UsageStatistics.Trends trends) {}

    public Overview overview() {
        long failed = jobs.failedCount();
        return new Overview(ServiceTime.now(), monitor.sample(), incidents.countUnacknowledged(),
                metrics.lifetime().recentFailures(), failed, controls.flags(), maintenance.current());
    }

    private List<SearchScope.Timing> searchTimings() {
        return Arrays.stream(SearchScope.values()).map(SearchScope::timing).filter(t -> t.calls() > 0).toList();
    }

    public Performance performance() {
        return new Performance(ServiceTime.now(), metrics.snapshot().routes(), searchTimings(),
                store.list("build", BUILD_LIMIT), store.list("size", SIZE_LIMIT).stream().map(e -> new Size(e.at(), e.amount())).toList(),
                monitor.pool(), monitor.slow());
    }

    public Usage usage() {
        return new Usage(store.audience(), chatClients.summary(), usageStatistics.trends(ServiceTime.now()));
    }

    // The native clients still read the original aggregate, including the full size and audit event shapes.
    public Map<String, Object> combined() {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("search", searchTimings());
        result.put("routes", metrics.snapshot().routes());
        result.put("builds", store.list("build", BUILD_LIMIT));
        result.put("sizes", store.list("size", SIZE_LIMIT));
        result.put("audits", store.list("audit", AUDIT_LIMIT));
        result.put("audience", store.audience());
        result.put("maintenance", maintenance.current());
        result.put("chatClients", chatClients.summary());
        result.put("flags", controls.flags());
        result.put("alerts", monitor.sample().alerts());
        result.put("pool", monitor.pool());
        result.put("slow", monitor.slow());
        return result;
    }

    public void schedule(Maintenance.Plan plan) {
        maintenance.schedule(plan);
    }

    public void toggle(String name, boolean enabled) {
        controls.toggle(name, enabled);
    }
}

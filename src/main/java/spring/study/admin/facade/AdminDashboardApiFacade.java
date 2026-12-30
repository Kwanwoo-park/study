package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.admin.component.DashboardRoutes;
import spring.study.admin.dto.PendingIncidentSummary;
import spring.study.admin.service.LoginMonitor;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.web.ApiResponses;
import spring.study.report.dto.PendingReportSummary;
import spring.study.report.service.ReportService;
import spring.study.studio.ops.JobMonitor;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AdminDashboardApiFacade {
    private static final int LIMIT = 5;
    private static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    private final ReportService reports;
    private final SystemIncidentService incidents;
    private final LoginMonitor logins;
    private final JobMonitor jobs;
    private final DashboardRoutes routes;

    public record Snapshot(long unacknowledged, long pendingReports, Long loginLocks, long failedJobs,
                           List<PendingReportSummary> reports, List<PendingIncidentSummary> incidents) {}

    public ResponseEntity<ApiResponses.Payload<Snapshot>> dashboard() {
        Page<PendingReportSummary> pending = reports.recentPending(LIMIT);
        Page<PendingIncidentSummary> open = incidents.pendingSummaries(LIMIT);
        return ApiResponses.object(new Snapshot(open.getTotalElements(), pending.getTotalElements(),
                logins.activeLockCount(), jobs.failedCount(), pending.getContent(),
                open.stream().map(this::summary).toList()));
    }

    private PendingIncidentSummary summary(PendingIncidentSummary incident) {
        String method = METHODS.contains(incident.requestMethod()) ? incident.requestMethod() : "HTTP";
        return new PendingIncidentSummary(incident.id(), incident.httpStatus(), method,
                routes.template(incident.requestPath()), incident.occurredAt(), incident.occurrenceCount());
    }
}

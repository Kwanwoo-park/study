package spring.study.admin.facade;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.annotation.Import;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import spring.study.H2JpaTest;
import spring.study.admin.component.DashboardRoutes;
import spring.study.admin.dto.PendingIncidentSummary;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.LoginMonitor;
import spring.study.admin.service.SystemIncidentService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.report.dto.PendingReportSummary;
import spring.study.report.entity.Report;
import spring.study.report.entity.ReportReason;
import spring.study.report.entity.ReportStatus;
import spring.study.report.entity.ReportTargetType;
import spring.study.report.service.ReportService;
import spring.study.studio.ops.JobMonitor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@H2JpaTest
@Import({ReportService.class, SystemIncidentService.class})
class AdminDashboardTest {
    @Autowired EntityManager em;
    @Autowired ReportService reports;
    @Autowired SystemIncidentService incidents;

    @Test
    void countsAllOpenItemsButOnlyShowsFiveLatestAndMasksTheRequestPath() {
        Member member = Member.builder().name("reporter").email("reporter@example.test").phone("test")
                .role(Role.USER).pwd("unused").birth("2000-01-01").profile("test.png").build();
        em.persist(member);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDateTime time = LocalDateTime.of(2026, 12, 30, 10, i);
            Report report = Report.builder().reporter(member).targetType(ReportTargetType.BOARD)
                    .targetId("post-" + i).reason(ReportReason.SPAM).description("private").snapshot("private")
                    .status(i == 6 ? ReportStatus.REVIEWING : ReportStatus.PENDING).build();
            em.persist(report);
            report.changeRegisterTime(time);
            ids.add(report.getId());
            SystemIncident incident = SystemIncident.builder().occurredAt(time).httpStatus(500)
                    .requestMethod("GET").requestPath(i == 4 ? "/unknown/private" : "/api/rooms/private-" + i)
                    .exceptionType("HTTP").errorMessage("private").build();
            if (i == 6) incident.acknowledge(time);
            em.persist(incident);
        }
        em.flush();
        em.clear();
        LoginMonitor logins = mock(LoginMonitor.class);
        JobMonitor jobs = mock(JobMonitor.class);
        when(logins.activeLockCount()).thenReturn(null);
        when(jobs.failedCount()).thenReturn(2L);
        AdminDashboardApiFacade facade = new AdminDashboardApiFacade(reports, incidents, logins, jobs, routes());
        AdminDashboardApiFacade.Snapshot result = facade.dashboard().getBody().fields();

        assertThat(result.pendingReports()).isEqualTo(6);
        assertThat(result.reports()).extracting(PendingReportSummary::id)
                .containsExactly(ids.get(5), ids.get(4), ids.get(3), ids.get(2), ids.get(1));
        assertThat(result.unacknowledged()).isEqualTo(6);
        assertThat(incidents.pendingHistory(0).getContent()).hasSize(6).noneMatch(SystemIncident::isAcknowledged);
        assertThat(result.incidents()).extracting(PendingIncidentSummary::requestPath)
                .containsExactly("/api/rooms/{id}", "미등록 경로", "/api/rooms/{id}", "/api/rooms/{id}", "/api/rooms/{id}");
        assertThat(result.loginLocks()).isNull();
        assertThat(result.failedJobs()).isEqualTo(2);
    }

    private DashboardRoutes routes() {
        RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
        RequestMappingInfo route = RequestMappingInfo.paths("/api/rooms/{id}").build();
        when(mapping.getHandlerMethods()).thenReturn(Map.of(route, mock(HandlerMethod.class)));
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("requestMappingHandlerMapping", mapping);
        DashboardRoutes routes = new DashboardRoutes(beans.getBeanProvider(RequestMappingHandlerMapping.class));
        routes.afterSingletonsInstantiated();
        return routes;
    }
}

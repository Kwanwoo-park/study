package spring.study.studio.ops;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.component.SystemResourceMonitor;

import static org.assertj.core.api.Assertions.*;

class JobMonitorTest {
    @Configuration
    @EnableScheduling
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @Import({JobMonitor.class, SystemResourceMonitor.class})
    static class Config {}

    @Test void runsOnlyRegisteredSafeJobsAndKeepsTheirSchedule() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var jobs = context.getBean(JobMonitor.class);
            assertThatThrownBy(() -> jobs.trigger("SavingsAutoTransferScheduler.processSavingsPayments"))
                    .isInstanceOf(ResponseStatusException.class);
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                    .until(() -> jobs.snapshot().stream().anyMatch(j -> !j.running() && j.last() != null && j.next() != null));
            jobs.trigger("SystemResourceMonitor.sample");
            assertThat(jobs.snapshot()).singleElement().satisfies(row -> {
                assertThat(row.last()).isNotNull();
                assertThat(row.next()).isNotNull();
                assertThat(row.manual()).isTrue();
            });
            assertThatThrownBy(() -> jobs.trigger("SystemResourceMonitor.sample")).isInstanceOf(ResponseStatusException.class);
        }
    }
}

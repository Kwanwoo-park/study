package spring.study.studio.ops;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.component.SystemResourceMonitor;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class JobMonitorTest {
    @Configuration
    @EnableScheduling
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @Import({JobMonitor.class, SystemResourceMonitor.class})
    static class Config {}

    public static class MixedBatch {
        @org.springframework.scheduling.annotation.Scheduled(initialDelay=600000,fixedDelay=600000)
        public void run() {
            BatchRun.process(java.util.List.of(1L,2L,3L), id->{
                if(id==2) throw new IllegalStateException("transient");
            });
        }
    }

    @Test void reportsPartialFailuresEvenWhenTheSchedulerContinues() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class,MixedBatch.class)) {
            context.getBean(MixedBatch.class).run();
            List<JobMonitor.Job> snapshot = context.getBean(JobMonitor.class).snapshot();
            assertThat(snapshot).filteredOn(job->job.name().endsWith("MixedBatch.run")).singleElement()
                    .satisfies(job->{
                        assertThat(job.last().total()).isEqualTo(3);
                        assertThat(job.last().succeeded()).isEqualTo(2);
                        assertThat(job.last().failed()).isEqualTo(1);
                        assertThat(job.failures()).hasSize(1);
                    });
        }
    }

    @Test void runsOnlyRegisteredSafeJobsAndKeepsTheirSchedule() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Config.class)) {
            JobMonitor jobs = context.getBean(JobMonitor.class);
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

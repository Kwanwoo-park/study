package spring.study.memo.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.memo.entity.MemoDraftCleanup;
import spring.study.memo.repository.MemoDraftCleanupRepository;
import spring.study.memo.service.MemoDraftService;
import java.time.Instant;

@Component
@Slf4j
@RequiredArgsConstructor
public class MemoDraftCleanupWorker {
    private final MemoDraftCleanupRepository jobs;
    private final MemoDraftService drafts;

    @Scheduled(fixedDelay = 30000, initialDelay = 5000)
    public void cleanup() {
        // The queue row is visible only after the withdrawal transaction commits.
        for (MemoDraftCleanup job : jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(Instant.now())) {
            Long id = job.getId();
            try {
                drafts.removeForWithdrawal(id, job.getOwnerId());
                jobs.deleteById(id);
            } catch (RuntimeException failure) {
                jobs.defer(id, Instant.now().plusSeconds(60));
                log.warn("탈퇴 회원 메모 초안 정리 재시도 예정: memoId={}, error={}", id, failure.getClass().getSimpleName());
            }
        }
    }
}

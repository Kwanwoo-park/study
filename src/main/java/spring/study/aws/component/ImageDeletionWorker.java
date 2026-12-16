package spring.study.aws.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.aws.entity.ImageDeletion;
import spring.study.aws.repository.ImageDeletionRepository;
import spring.study.aws.service.ImageS3Service;
import java.time.Instant;

@Component
@RequiredArgsConstructor
@Slf4j
public class ImageDeletionWorker {
    private final ImageDeletionRepository jobs;
    private final ImageS3Service images;

    @Scheduled(fixedDelay = 15000, initialDelay = 15000)
    public void run() {
        runDue(Instant.now());
    }

    public void runDue(Instant cutoff) {
        for (ImageDeletion job : jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(cutoff)) {
            try {
                images.removeIfUnused(job.getLocation());
                jobs.deleteById(job.getId());
            } catch (RuntimeException error) {
                job.retry();
                jobs.save(job);
                log.warn("이미지 삭제 재시도 예정 (작업 {}, {}회)", job.getId(), job.getAttempts());
            }
        }
    }
}

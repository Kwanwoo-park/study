package spring.study.memo.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import spring.study.memo.entity.MemoDraftCleanup;

import java.time.Instant;
import java.util.List;

public interface MemoDraftCleanupRepository extends JpaRepository<MemoDraftCleanup, Long> {
    List<MemoDraftCleanup> findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(Instant now);

    // A second worker may already have removed this job. Never merge it back into the queue.
    @Transactional
    @Modifying
    @Query("update MemoDraftCleanup j set j.dueAt = :due where j.id = :id")
    void defer(long id, Instant due);
}

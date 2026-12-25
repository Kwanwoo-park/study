package spring.study.admin.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.entity.IntegrationEventLog;
import spring.study.admin.entity.IntegrationEventLogBroker;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.common.dto.EntityIdProjection;

import java.time.LocalDateTime;
import java.util.List;

public interface IntegrationEventLogRepository extends JpaRepository<IntegrationEventLog, Long> {
    @Transactional(readOnly = true)
    @Query("""
            select e from IntegrationEventLog e where e.occurredAt >= :since
            and (:broker is null or e.broker = :broker)
            and (:operation is null or e.operation = :operation)
            and (:outcome is null or e.outcome = :outcome)
            and (:beforeId is null or e.id < :beforeId) order by e.id desc
            """)
    Slice<IntegrationEventLog> search(@Param("since") LocalDateTime since, @Param("broker") IntegrationEventLogBroker broker,
                                      @Param("operation") IntegrationEventLogOperation operation, @Param("outcome") IntegrationEventLogOutcome outcome,
                                      @Param("beforeId") Long beforeId, Pageable pageable);

    @Transactional(readOnly = true)
    List<EntityIdProjection> findByOccurredAtBeforeOrderByOccurredAtAscIdAsc(LocalDateTime cutoff, Pageable pageable);
}

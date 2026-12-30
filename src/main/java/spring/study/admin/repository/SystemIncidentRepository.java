package spring.study.admin.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import spring.study.admin.dto.PendingIncidentSummary;
import spring.study.admin.entity.SystemIncident;
import spring.study.common.dto.EntityIdProjection;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SystemIncidentRepository extends JpaRepository<SystemIncident, Long> {
    @Transactional
    @Modifying
    @Query("update SystemIncident i set i.requestIp = null, i.openKey = null where i.requestIp is not null and i.occurredAt < :cutoff")
    int expireAddresses(LocalDateTime cutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update SystemIncident incident " +
            "set incident.acknowledged = true, incident.acknowledgedAt = :acknowledgedAt, incident.openKey = null " +
            "where incident.acknowledged = false")
    int acknowledgeAll(@Param("acknowledgedAt") LocalDateTime acknowledgedAt);

    @Modifying
    @Query("""
            update SystemIncident i
            set i.occurrenceCount = i.occurrenceCount + 1,
                i.firstAt = case when coalesce(i.firstAt,i.occurredAt)>:time then :time else coalesce(i.firstAt,i.occurredAt) end,
                i.occurredAt = case when i.occurredAt < :time then :time else i.occurredAt end
            where i.id = :id and i.acknowledged = false
            """)
    int recordRecurrence(@Param("id") Long id, @Param("time") LocalDateTime time);

    @Transactional(readOnly = true)
    List<SystemIncident> findTop30ByAcknowledgedFalseOrderByOccurredAtDesc();

    Page<PendingIncidentSummary> findByAcknowledgedFalseOrderByOccurredAtDescIdDesc(Pageable pageable);

    Page<SystemIncident> findByAcknowledgedFalse(Pageable pageable);

    Page<SystemIncident> findByHttpStatusBetween(int firstStatus, int lastStatus, Pageable pageable);

    @Transactional(readOnly = true)
    long countByAcknowledgedFalse();

    @Transactional(readOnly = true)
    Optional<EntityIdProjection> findByOpenKey(String openKey);
}

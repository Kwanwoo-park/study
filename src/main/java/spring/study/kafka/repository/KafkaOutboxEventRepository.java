package spring.study.kafka.repository;

import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.dto.OutboxCreatedAtProjection;
import spring.study.kafka.dto.KafkaOutboxFailure;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface KafkaOutboxEventRepository extends JpaRepository<KafkaOutboxEvent, Long> {
    // A delayed or leased head blocks only its own stream, never another room.
    @Query("""
            select e.id from KafkaOutboxEvent e
            where e.deadLettered = false and (e.nextAttemptAt is null or e.nextAttemptAt <= :now)
              and not exists (select p.id from KafkaOutboxEvent p
                  where p.topic = e.topic and (p.eventKey = e.eventKey or (p.eventKey is null and e.eventKey is null))
                    and p.deadLettered = false and p.id < e.id)
            order by e.id
            """)
    List<Long> readyIds(@Param("now") LocalDateTime now, Pageable pageable);

    @Query("select min(e.nextAttemptAt) from KafkaOutboxEvent e where e.deadLettered = false and e.nextAttemptAt > :now")
    LocalDateTime nextWakeup(@Param("now") LocalDateTime now);

    @Modifying
    @Query("delete from KafkaOutboxEvent e where e.id = :id and e.dispatchToken = :token")
    int deleteClaim(@Param("id") long id, @Param("token") String token);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<KafkaOutboxEvent> findForUpdateById(Long id);

    @Query("""
            select new spring.study.kafka.dto.KafkaOutboxFailure(event.id, event.topic, event.createdAt, event.attemptCount)
            from KafkaOutboxEvent event
            where event.deadLettered = true and (:beforeId is null or event.id < :beforeId)
            order by event.id desc
            """)
    Slice<KafkaOutboxFailure> findFailures(@Param("beforeId") Long beforeId, Pageable pageable);

    @Transactional(readOnly = true)
    long countByDeadLetteredTrue();

    @Transactional(readOnly = true)
    long countByDeadLetteredFalse();

    @Transactional(readOnly = true)
    Optional<OutboxCreatedAtProjection> findFirstByDeadLetteredFalseAndCreatedAtIsNotNullOrderByCreatedAtAsc();
}

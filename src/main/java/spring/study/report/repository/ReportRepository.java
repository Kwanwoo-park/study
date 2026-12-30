package spring.study.report.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import spring.study.member.entity.Member;
import spring.study.report.dto.PendingReportSummary;
import spring.study.report.entity.Report;
import spring.study.report.entity.ReportStatus;
import spring.study.report.entity.ReportTargetType;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReportRepository extends JpaRepository<Report, Long> {
    Page<PendingReportSummary> findByStatusOrderByRegisterTimeDescIdDesc(ReportStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    Page<Report> findByReporter(Member reporter, Pageable pageable);

    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    Page<Report> findByStatus(ReportStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    Page<Report> findByStatusIn(List<ReportStatus> statuses, Pageable pageable);

    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    List<Report> findByStatus(ReportStatus status, Sort sort);

    @Override
    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    Page<Report> findAll(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "reporter")
    @Transactional(readOnly = true)
    Optional<Report> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "reporter")
    Optional<Report> findForUpdateByIdAndReporterIsNotNull(Long id);

    @Transactional(readOnly = true)
    boolean existsByReporterAndTargetTypeAndTargetIdAndStatusNot(
            Member reporter,
            ReportTargetType targetType,
            String targetId,
            ReportStatus status
    );

    boolean existsByPendingWord(String word);

    @Transactional
    void deleteByReporter(Member reporter);
}

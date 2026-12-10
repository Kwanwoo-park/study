package spring.study.appeal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.appeal.entity.Appeal;
import spring.study.appeal.entity.AppealStatus;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Optional;

public interface AppealRepository extends JpaRepository<Appeal, Long> {
    @Modifying(flushAutomatically = true)
    @Query("update Appeal a set a.relatedSanction = null where a.relatedSanction.id in " +
            "(select s.id from MemberSanction s where s.member = :member or s.issuedBy = :member or s.report.reporter = :member)")
    void updateRelatedSanction(@Param("member") Member member);

    @Transactional(readOnly = true)
    boolean existsByMemberAndStatusIn(Member member, List<AppealStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appeal a where a.id = :id")
    Optional<Appeal> findForDecision(@Param("id") Long id);

    @EntityGraph(attributePaths = {"member", "relatedSanction", "relatedSanction.report"})
    @Transactional(readOnly = true)
    List<Appeal> findByMemberOrderByRegisterTimeDesc(Member member);

    @EntityGraph(attributePaths = {"member", "relatedSanction", "relatedSanction.report"})
    @Transactional(readOnly = true)
    Page<Appeal> findByStatus(AppealStatus status, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"member", "relatedSanction", "relatedSanction.report"})
    Page<Appeal> findAll(Pageable pageable);

    @Transactional
    void deleteByMember(Member member);
}

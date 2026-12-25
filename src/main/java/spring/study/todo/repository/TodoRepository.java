package spring.study.todo.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import spring.study.member.entity.Member;
import spring.study.todo.entity.Todo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TodoRepository extends JpaRepository<Todo, Long> {
    @Query("""
        select t from todo t where t.member = :viewer and (
            lower(t.content) like :#{#patterns.original()} escape '!'
            or lower(t.content) like :#{#patterns.english()} escape '!'
            or lower(t.content) like :#{#patterns.korean()} escape '!')
        order by t.completed, t.id desc
        """)
    List<Todo> searchOwn(@Param("viewer") Member viewer,
        @Param("patterns") spring.study.common.search.KeyboardSearch.LikePatterns patterns, Pageable page);

    @Transactional(readOnly = true)
    @EntityGraph(attributePaths = "series")
    Page<Todo> findByMember(Member member, Pageable pageable);

    @Transactional(readOnly = true)
    @EntityGraph(attributePaths = "series")
    Page<Todo> findByMemberAndCompleted(Member member, boolean completed, Pageable pageable);

    @EntityGraph(attributePaths = "series")
    Page<Todo> findByMemberAndCompletedFalseAndDueDateBefore(Member member, LocalDate today, Pageable pageable);

    @EntityGraph(attributePaths = "series")
    @Query("""
            select t from todo t where t.member = :member and t.completed = false
                and t.dueDate >= :today and coalesce(t.startDate, t.dueDate) <= :today
            """)
    Page<Todo> findActiveOn(@Param("member") Member member, @Param("today") LocalDate today, Pageable pageable);

    @EntityGraph(attributePaths = "series")
    @Query("""
            select t from todo t where t.member = :member and t.completed = false
                and t.dueDate > :today and (t.startDate is null or t.startDate > :today)
            """)
    Page<Todo> findUpcoming(@Param("member") Member member, @Param("today") LocalDate today, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("""
            select t.id from todo t
            where t.dueDate = :date and t.completed = false and t.id > :afterId
                and (t.dueNotifiedOn is null or t.dueNotifiedOn < :date)
            order by t.id
            """)
    List<Long> findDueNotificationIds(@Param("date") LocalDate date, @Param("afterId") long afterId, Pageable pageable);

    // Claim the reminder while preserving the todo's edit timestamp.
    @Modifying
    @Query("""
            update todo t set t.dueNotifiedOn = :date
            where t.id = :id and t.dueDate = :date and t.completed = false
                and (t.dueNotifiedOn is null or t.dueNotifiedOn < :date)
            """)
    int markDueDateNotified(@Param("id") Long id, @Param("date") LocalDate date);

    @EntityGraph(attributePaths = "series")
    Page<Todo> findByMemberAndCompletedTrueAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(
            Member member, LocalDateTime start, LocalDateTime end, Pageable pageable);

    @Transactional(readOnly = true)
    @EntityGraph(attributePaths = "series")
    Optional<Todo> findByIdAndMember(Long id, Member member);

    void deleteByMember(Member member);
}

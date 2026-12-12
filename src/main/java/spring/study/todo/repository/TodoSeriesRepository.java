package spring.study.todo.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import spring.study.member.entity.Member;
import spring.study.todo.entity.TodoSeries;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TodoSeriesRepository extends JpaRepository<TodoSeries, Long> {
    @Query("select s.id from TodoSeries s where s.nextDue <= :date and s.id > :afterId order by s.id")
    List<Long> findDueIds(LocalDate date, long afterId, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TodoSeries> findLockedById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TodoSeries> findLockedByIdAndMember(Long id, Member member);
}

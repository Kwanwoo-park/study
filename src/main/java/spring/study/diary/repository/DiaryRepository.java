package spring.study.diary.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.diary.entity.Diary;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;

@Repository
public interface DiaryRepository extends JpaRepository<Diary, Long> {
    @Transactional(readOnly = true)
    List<Diary> findByMember(Member member, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("""
            select d from diary d where d.member = :member and (
                   lower(d.title) like :#{#patterns.original()} escape '!'
                or lower(d.title) like :#{#patterns.english()} escape '!'
                or lower(d.title) like :#{#patterns.korean()} escape '!' )
            """)
    Page<Diary> searchByTitle(@Param("member") Member member, @Param("patterns") LikePatterns patterns, Pageable pageable);

    Page<Diary> findByMemberAndRegisterTimeGreaterThanEqualAndRegisterTimeLessThan(
            Member member, LocalDateTime start, LocalDateTime end, Pageable pageable);

    @Transactional(readOnly = true)
    Optional<Diary> findByIdAndMember(Long id, Member member);

    @Transactional(readOnly = true)
    long countByMember(Member member);

    void deleteByMember(Member member);
}

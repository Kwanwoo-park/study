package spring.study.diary.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.entity.Diary;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface DiaryRepository extends JpaRepository<Diary, Long> {
    @Transactional(readOnly = true)
    Page<DiaryListResponseDto> findByMember(Member member, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("""
            select new spring.study.diary.dto.DiaryListResponseDto(d.id, d.title, d.registerTime)
            from diary d where d.member = :member and (
                   lower(d.title) like :#{#patterns.original()} escape '!'
                or lower(d.title) like :#{#patterns.english()} escape '!'
                or lower(d.title) like :#{#patterns.korean()} escape '!' )
            """)
    Page<DiaryListResponseDto> searchByTitle(@Param("member") Member member, @Param("patterns") LikePatterns patterns, Pageable pageable);

    Page<DiaryListResponseDto> findByMemberAndRegisterTimeGreaterThanEqualAndRegisterTimeLessThan(
            Member member, LocalDateTime start, LocalDateTime end, Pageable pageable);

    @Transactional(readOnly = true)
    Optional<Diary> findByIdAndMember(Long id, Member member);

    void deleteByMember(Member member);
}

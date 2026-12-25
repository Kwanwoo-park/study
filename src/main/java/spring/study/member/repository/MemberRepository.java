package spring.study.member.repository;

import jakarta.persistence.LockModeType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import spring.study.member.dto.MemberSearchResponseDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.entity.MemberStatus;
import spring.study.common.dto.EntityIdProjection;
import spring.study.common.search.KeyboardSearch.LikePatterns;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface MemberRepository extends JpaRepository<Member, Long> {
    @Transactional(readOnly = true)
    Page<Member> findByRegisterTimeBetweenOrderByRegisterTimeDescIdDesc(LocalDateTime start, LocalDateTime end, Pageable pageable);

    @Transactional(readOnly = true)
    Optional<Member> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from member m where m.email = :email")
    Optional<Member> findByEmailForUpdate(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from member m where m.id = :id")
    Optional<Member> findByIdForUpdate(@Param("id") Long id);

    @Transactional(readOnly = true)
    List<Member> findByEmailIn(Collection<String> emails);

    @Transactional(readOnly = true)
    @Query("""
            select new spring.study.member.dto.MemberSearchResponseDto(m.id, m.name, m.profile)
            from member m
            where (:beforeId is null or m.id < :beforeId)
              and (m.visibility = spring.study.common.entity.CommonVisibility.PUBLIC
                   or m = :viewer
                   or exists (select f.id from follow f where f.follower = :viewer and f.following = m))
              and (lower(m.name) like :#{#patterns.original()} escape '!'
                   or lower(m.name) like :#{#patterns.english()} escape '!'
                   or lower(m.name) like :#{#patterns.korean()} escape '!')
            order by m.id desc
            """)
    Slice<MemberSearchResponseDto> searchVisibleByName(@Param("viewer") Member viewer,
                                                      @Param("patterns") LikePatterns patterns,
                                                      @Param("beforeId") Long beforeId, Pageable pageable);

    @Transactional(readOnly = true)
    List<Member> findByIdIn(List<Long> idList);

    // Restrict both OR branches to the candidate member IDs.
    @Transactional(readOnly = true)
    List<EntityIdProjection> findByIdInAndLastLoginTimeIsNullOrIdInAndLastLoginTimeLessThanEqual(Collection<Long> neverLoggedInMemberIds, Collection<Long> inactiveMemberIds, LocalDateTime cutoff);

    @Transactional(readOnly = true)
    Member findByPhoneAndBirth(String phone, String birth);

    @Transactional(readOnly = true)
    Member findByRole(Role role);

    @Transactional(readOnly = true)
    List<Member> findAllByRole(Role role);

    @Transactional(readOnly = true)
    Boolean existsByEmail(String email);

    @Transactional(readOnly = true)
    Boolean existsByPhone(String phone);

    @Transactional(readOnly = true)
    List<Member> findByAccountStatusAndSuspendedUntilLessThanEqual(MemberStatus accountStatus, LocalDateTime suspendedUntil);
}

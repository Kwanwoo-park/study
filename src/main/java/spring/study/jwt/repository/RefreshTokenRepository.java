package spring.study.jwt.repository;

import jakarta.persistence.LockModeType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.dto.RefreshTokenMemberIdProjection;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, String> {
    @Query("select t.sessionId from RefreshToken t where t.sessionId in :ids and t.expiresAt > :now")
    java.util.Set<String> liveSessions(List<String> ids, Instant now);

    boolean existsBySessionIdAndMemberIdAndExpiresAtAfter(String sessionId, Long memberId, Instant now);

    List<RefreshToken> findTop50ByMemberIdAndSessionIdIsNotNullAndExpiresAtAfterOrderByLastSeenAtDesc(Long memberId, Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.sessionId = :sessionId and t.memberId = :memberId")
    int revokeSession(String sessionId, Long memberId);

    @Modifying
    @Query("update RefreshToken t set t.lastSeenAt = :now where t.sessionId = :sessionId and t.memberId = :memberId and t.lastSeenAt < :cutoff")
    void touchSession(String sessionId, Long memberId, Instant now, Instant cutoff);

    @Transactional(readOnly = true)
    boolean existsByJtiAndMemberIdAndExpiresAtAfter(String jti, Long memberId, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findForUpdateByJtiAndMemberId(String jti, Long memberId);

    @Transactional(readOnly = true)
    boolean existsByMemberIdAndExpiresAtAfter(Long memberId, Instant now);

    @Transactional(readOnly = true)
    List<RefreshToken> findByExpiresAtLessThanEqual(Instant now);

    @Transactional(readOnly = true)
    List<RefreshToken> findTop50ByExpiresAtAfterOrderByExpiresAtDesc(Instant now);

    @Transactional(readOnly = true)
    List<RefreshTokenMemberIdProjection> findDistinctBy();

    @Query("select t.sessionId from RefreshToken t where t.memberId = :memberId and t.sessionId is not null")
    List<String> sessionIds(Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByMemberIdAndSessionId(Long memberId, String sessionId);

    void deleteByMemberId(Long memberId);
}

package spring.study.jwt.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.repository.RefreshTokenRepository;
import spring.study.jwt.dto.RefreshTokenMemberIdProjection;
import spring.study.jwt.dto.DeviceSessionRevoked;
import spring.study.jwt.dto.SecurityNotice;
import spring.study.jwt.dto.TokenClaims;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class RefreshTokenService {
    private final RefreshTokenRepository refreshTokenRepository;
    private final ApplicationEventPublisher events;

    public void save(String jti, Member member, Duration ttl) {
        save(jti, member, ttl, null);
    }

    @Transactional
    public void save(String jti, Member member, Duration ttl, String ipAddress) {
        refreshTokenRepository.save(new RefreshToken(jti, member.getId(), ttl, ipAddress));
    }

    public void saveSession(String jti, Member member, Duration ttl, String ipAddress, String sessionId, String client) {
        refreshTokenRepository.save(new RefreshToken(jti, member.getId(), ttl, ipAddress, sessionId, client));
        events.publishEvent(new SecurityNotice(member.getId(), member.getEmail(), client));
    }

    @Transactional(readOnly = true)
    public boolean isSessionValid(String sessionId, Long memberId) {
        return sessionId != null && refreshTokenRepository.existsBySessionIdAndMemberIdAndExpiresAtAfter(sessionId, memberId, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<RefreshToken> sessions(Long memberId) {
        return refreshTokenRepository.findTop50ByMemberIdAndSessionIdIsNotNullAndExpiresAtAfterOrderByLastSeenAtDesc(memberId, Instant.now());
    }

    public boolean revokeSession(String sessionId, Long memberId) {
        return refreshTokenRepository.revokeSession(sessionId, memberId) > 0;
    }

    public void touchSession(String sessionId, Long memberId) {
        if (sessionId == null) return;
        Instant now = Instant.now();
        refreshTokenRepository.touchSession(sessionId, memberId, now, now.minus(Duration.ofMinutes(15)));
    }

    @Transactional(readOnly = true)
    public RefreshToken findOldToken(String oldJti) {
        return refreshTokenRepository.findById(oldJti).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<Long> findDistinctMemberIds() {
        return refreshTokenRepository.findDistinctBy().stream().map(RefreshTokenMemberIdProjection::memberId).toList();
    }

    @Transactional
    public void deleteOldToken(RefreshToken oldToken) {
        refreshTokenRepository.delete(oldToken);
        refreshTokenRepository.flush();
        if (oldToken.getSessionId() != null) events.publishEvent(new DeviceSessionRevoked(oldToken.getSessionId()));
    }

    @Transactional(readOnly = true)
    public boolean isValid(String jti, Long memberId) {
        return refreshTokenRepository.existsByJtiAndMemberIdAndExpiresAtAfter(jti, memberId, Instant.now());
    }

    /** The signed predecessor never authenticates. Spare a concurrent successful rotation for 15 seconds. */
    public void rejectReuse(TokenClaims claims) {
        if (claims.sessionId() == null) return;
        refreshTokenRepository.findByMemberIdAndSessionId(claims.memberId(), claims.sessionId())
                .filter(token -> !token.getJti().equals(claims.jti()))
                .filter(token -> token.getLastSeenAt() == null || token.getLastSeenAt().isBefore(Instant.now().minusSeconds(15)))
                .ifPresent(this::deleteOldToken);
    }

    public boolean replace(String oldJti, String newJti, Member member, Duration ttl, String ipAddress) {
        RefreshToken current = refreshTokenRepository.findForUpdateByJtiAndMemberId(oldJti, member.getId()).orElse(null);
        if (current == null || !current.getExpiresAt().isAfter(Instant.now())) return false;

        refreshTokenRepository.delete(current);
        if (current.getSessionId() != null) refreshTokenRepository.flush();
        refreshTokenRepository.saveAndFlush(new RefreshToken(newJti, member.getId(), ttl, ipAddress,
                current.getSessionId(), current.getClient()));
        return true;
    }

    @Transactional(readOnly = true)
    public List<RefreshToken> findExpiredTokens(Instant now) {
        return refreshTokenRepository.findByExpiresAtLessThanEqual(now);
    }

    @Transactional
    public void revoke(Long memberId) {
        List<String> sessions = refreshTokenRepository.sessionIds(memberId);
        refreshTokenRepository.deleteByMemberId(memberId);
        sessions.forEach(id -> events.publishEvent(new DeviceSessionRevoked(id)));
        refreshTokenRepository.flush();
    }

    @Transactional
    public void deleteAllInBatch(List<RefreshToken> expiredTokens) {
        refreshTokenRepository.deleteAllInBatch(expiredTokens);
    }

    @Transactional(readOnly = true)
    public List<RefreshToken> findAllMemberIds() {
        return refreshTokenRepository.findTop50ByExpiresAtAfterOrderByExpiresAtDesc(Instant.now());
    }

    @Transactional(readOnly = true)
    public boolean hasValidToken(Long memberId, Instant now) {
        return refreshTokenRepository.existsByMemberIdAndExpiresAtAfter(memberId, now);
    }
}

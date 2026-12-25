package spring.study.jwt.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class SessionRenewal {
    private final JwtTokenProvider provider;
    private final MemberService members;
    private final RefreshTokenService refreshTokens;
    private final MemberTokenCacheService cache;
    private final RefreshTokenRotation rotation;

    /** Called after authentication. An empty result means a concurrent request won rotation. */
    public Optional<AuthenticationTokens> renew(Member member, TokenClaims claims, String currentToken, String ip) {
        if (provider.shouldRotateRefresh(claims.expiresAt())) return rotateTokens(member, claims, ip);
        String sessionId = claims.sessionId();
        IssuedToken access = provider.createAccessToken(member, sessionId, claims.adminVerifiedAt());
        refreshTokens.touchSession(sessionId, member.getId());
        updateLoginIfDue(member, claims.expiresAt());
        return Optional.of(new AuthenticationTokens(access.value(), currentToken,
                access.expiresAt(), claims.expiresAt()));
    }

    public Optional<AuthenticationTokens> rotateTokens(Member member, TokenClaims claims, String ip) {
        IssuedToken access = provider.createAccessToken(member, claims.sessionId(), claims.adminVerifiedAt());
        IssuedToken refresh = provider.createRefreshToken(member, claims.sessionId(), claims.adminVerifiedAt());
        if (!rotation.rotate(claims.jti(), refresh.jti(), member, provider.refreshTokenDuration(), ip)) {
            return Optional.empty();
        }
        return Optional.of(AuthenticationTokens.of(access, refresh));
    }

    private void updateLoginIfDue(Member member, Instant expiration) {
        LocalDateTime previous = member.getLastLoginTime();
        if (previous != null && previous.isAfter(LocalDateTime.now().minusDays(1))) return;

        Member updated = members.updateLastLoginTime(member.getId());
        cache.save(updated, Duration.between(Instant.now(), expiration));
    }
}

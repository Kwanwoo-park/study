package spring.study.jwt.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import spring.study.common.exception.JwtValidationException;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.entity.TokenName;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LoginSessions {
    private final JwtTokenProvider provider;
    private final MemberTokenCacheService cache;
    private final RefreshTokenService refreshTokens;
    private final JwtCookieService cookies;

    public void startWeb(Member member, HttpServletRequest request, HttpServletResponse response, String ip) {
        if (member.getRole() == Role.ADMIN) throw new IllegalStateException("Admin verification required");
        completeWeb(member, request, response, ip);
    }

    void completeWeb(Member member, HttpServletRequest request, HttpServletResponse response, String ip) {
        // Register the new session before revoking the previous browser token.
        AuthenticationTokens tokens = issue(member, ip, "WEB");
        if (request != null) {
            revoke(cookies.currentRefreshToken(request));
            cookies.rememberRefreshToken(request, tokens.refreshToken());
        }
        cookies.writeAccessToken(response, tokens.accessToken(), provider.accessTokenDuration());
        cookies.writeRefreshToken(response, tokens.refreshToken(), provider.refreshTokenDuration());
    }

    public void endWeb(HttpServletRequest request, HttpServletResponse response) {
        revoke(cookies.currentRefreshToken(request));
        cookies.clearAuthCookies(response);
        SecurityContextHolder.clearContext();
    }

    public AuthenticationTokens startMobile(Member member, String ip) {
        if (member.getRole() == Role.ADMIN) throw new IllegalStateException("Admin verification required");
        return completeMobile(member, ip);
    }

    AuthenticationTokens completeMobile(Member member, String ip) {
        return issue(member, ip, spring.study.chat.client.DeviceIdentity.platform());
    }

    private AuthenticationTokens issue(Member member, String ip, String client) {
        String sessionId = UUID.randomUUID().toString();
        Instant verified = member.getRole() == Role.ADMIN ? Instant.now() : null;
        IssuedToken access = provider.createAccessToken(member, sessionId, verified);
        IssuedToken refresh = provider.createRefreshToken(member, sessionId, verified);
        Duration ttl = provider.refreshTokenDuration();
        refreshTokens.saveSession(refresh.jti(), member, ttl, ip, sessionId, client);
        cache.save(member, ttl);
        return AuthenticationTokens.of(access, refresh);
    }

    /** A superseded token must not trigger a member lookup or overwrite newer browser cookies. */
    public Optional<TokenClaims> currentRefresh(String token) {
        TokenClaims claims = provider.parse(token, TokenName.REFRESH.getValue());
        if (claims.sessionId() == null) return Optional.empty();
        if (refreshTokens.isValid(claims.jti(), claims.memberId())) return Optional.of(claims);
        refreshTokens.rejectReuse(claims);
        return Optional.empty();
    }

    public Optional<Member> findMember(TokenClaims claims) {
        return cache.findOrLoad(claims.memberId(), provider.refreshTokenDuration());
    }

    public OptionalLong revoke(String value) {
        if (value == null || value.isBlank()) return OptionalLong.empty();
        try {
            TokenClaims claims = provider.parse(value, TokenName.REFRESH.getValue());
            revokeById(claims.jti());
            return OptionalLong.of(claims.memberId());
        } catch (JwtValidationException ignored) {
            // Logout remains idempotent for expired or malformed tokens.
            return OptionalLong.empty();
        }
    }

    public void revokeById(String jti) {
        RefreshToken old = refreshTokens.findOldToken(jti);
        if (old == null) return;
        refreshTokens.deleteOldToken(old);
        if (!refreshTokens.hasValidToken(old.getMemberId(), Instant.now())) {
            cache.delete(old.getMemberId());
        }
    }
}

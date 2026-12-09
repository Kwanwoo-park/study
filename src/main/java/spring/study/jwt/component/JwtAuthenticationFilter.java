package spring.study.jwt.component;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import spring.study.common.exception.JwtValidationException;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.entity.TokenName;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.common.service.OnlineUserService;
import spring.study.common.service.ClientIpResolver;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.dto.TokenClaims;
import spring.study.member.service.MemberService;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    public static final String SESSION_ID = JwtAuthenticationFilter.class.getName() + ".sessionId";
    private static final String ADMIN_REQUEST = JwtAuthenticationFilter.class.getName() + ".ADMIN_REQUEST";
    private static final Set<String> TOKEN_MANAGEMENT_PATHS = Set.of(
            "/api/member/login", "/api/member/logout",
            "/api/mobile/auth/login", "/api/mobile/auth/refresh", "/api/mobile/auth/logout",
            "/api/mobile/auth/oauth/exchange"
    );
    private final JwtTokenProvider tokenProvider;
    private final MemberService memberService;
    private final JwtCookieService cookieService;
    private final RefreshTokenService refreshTokenService;
    private final MemberTokenCacheService memberTokenCacheService;
    private final OnlineUserService onlineUserService;
    private final RefreshTokenRotation rotation;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            Member member = authenticateAccessToken(request);

            if (member == null)
                member = refreshAuthentication(request, response);

            if (member != null) {
                setAuthentication(member);
                if (member.getRole() == Role.ADMIN) {
                    // Tomcat records the response after Spring Security clears its context.
                    request.setAttribute(ADMIN_REQUEST, Boolean.TRUE);
                }

                if (readBearerToken(request) != null) {
                    onlineUserService.markMobileActive(member.getId());
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    public static boolean isAdminRequest(HttpServletRequest request) {
        return request != null && Boolean.TRUE.equals(request.getAttribute(ADMIN_REQUEST));
    }

    private Member authenticateAccessToken(HttpServletRequest request) {
        String token = readBearerToken(request);

        if (token == null)
            token = cookieService.read(request, JwtCookieService.ACCESS_COOKIE);

        if (token == null)
            return null;

        try {
            TokenClaims claims = tokenProvider.parse(token, TokenName.ACCESS.getValue());
            Member member = loadActiveMember(claims);
            if (member == null || claims.sessionId() != null && !refreshTokenService.isSessionValid(claims.sessionId(), member.getId())) return null;
            request.setAttribute(SESSION_ID, claims.sessionId());
            return member;
        } catch (JwtValidationException ignored) {
            return null;
        }
    }

    private Member refreshAuthentication(HttpServletRequest request, HttpServletResponse response) {
        if (readBearerToken(request) != null)
            return null;

        String token = cookieService.read(request, JwtCookieService.REFRESH_COOKIE);

        if (token == null)
            return null;

        try {
            TokenClaims claims = tokenProvider.parse(token, TokenName.REFRESH.getValue());

            if (!refreshTokenService.isValid(claims.jti(), claims.memberId()))
                return null;

            Member member = loadActiveMember(claims);

            if (member == null) {
                revokeInactiveToken(claims);
                cookieService.clearAuthCookies(response);

                return null;
            }

            // These endpoints issue or revoke tokens themselves. Do not rotate immediately before them.
            String path = request.getRequestURI().substring(request.getContextPath().length());
            request.setAttribute(SESSION_ID, claims.sessionId());

            if (TOKEN_MANAGEMENT_PATHS.contains(path) || path.startsWith("/login/oauth2/code/"))
                return member;

            IssuedToken accessToken = claims.sessionId() == null ? tokenProvider.createAccessToken(member)
                    : tokenProvider.createAccessToken(member, claims.sessionId());

            if (tokenProvider.shouldRotateRefresh(claims.expiresAt())) {
                if (!rotateRefreshCookie(claims, member, request, response)) return null;
            } else {
                refreshLastLoginIfDue(member, claims.expiresAt());
                refreshTokenService.touchSession(claims.sessionId(), member.getId());
            }

            cookieService.writeAccessToken(response, accessToken.value(), tokenProvider.accessTokenDuration());

            return member;
        } catch (JwtValidationException ignored) {
            cookieService.clearAuthCookies(response);

            return null;
        }
    }

    private void revokeInactiveToken(TokenClaims claims) {
        RefreshToken oldToken = refreshTokenService.findOldToken(claims.jti());
        if (oldToken == null) return;

        refreshTokenService.deleteOldToken(oldToken);
        if (!refreshTokenService.hasValidToken(oldToken.getMemberId(), Instant.now())) {
            memberTokenCacheService.delete(oldToken.getMemberId());
        }
    }

    private boolean rotateRefreshCookie(TokenClaims claims, Member member, HttpServletRequest request, HttpServletResponse response) {
        IssuedToken refreshToken = claims.sessionId() == null ? tokenProvider.createRefreshToken(member)
                : tokenProvider.createRefreshToken(member, claims.sessionId());
        boolean rotated = rotation.rotate(claims.jti(), refreshToken.jti(), member,
                tokenProvider.refreshTokenDuration(), ClientIpResolver.resolve(request));
        // An overlapping request may already have installed the replacement cookies.
        if (!rotated) return false;

        cookieService.writeRefreshToken(response, refreshToken.value(), tokenProvider.refreshTokenDuration());
        cookieService.rememberRefreshToken(request, refreshToken.value());
        return true;
    }

    private void refreshLastLoginIfDue(Member member, Instant expiration) {
        LocalDateTime previous = member.getLastLoginTime();
        if (previous != null && previous.isAfter(LocalDateTime.now().minusDays(1))) return;

        memberService.updateLastLoginTime(member.getId());
        memberTokenCacheService.save(member, Duration.between(Instant.now(), expiration));
    }

    private Member loadActiveMember(TokenClaims claims) {
        Member member = memberTokenCacheService
                .findOrLoad(claims.memberId(), tokenProvider.refreshTokenDuration())
                .orElse(null);

        if (member == null || member.isAccessBlocked() || !member.getEmail().equals(claims.email()))
            return null;

        return member;
    }

    private void setAuthentication(Member member) {
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(member, null, member.getAuthorities());

        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private String readBearerToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");

        if (authorization == null || !authorization.startsWith("Bearer "))
            return null;

        String token = authorization.substring(7).trim();

        return token.isEmpty() ? null : token;
    }
}

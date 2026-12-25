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
import spring.study.common.component.ClientIpResolver;
import spring.study.common.exception.JwtValidationException;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.entity.TokenName;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.io.IOException;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    public static final String SESSION_ID = JwtAuthenticationFilter.class.getName() + ".sessionId";
    public static final String ADMIN_VERIFIED_AT = JwtAuthenticationFilter.class.getName() + ".adminVerifiedAt";
    private static final String VERIFIED_ROLE = JwtAuthenticationFilter.class.getName() + ".verifiedRole";
    private static final Set<String> TOKEN_MANAGEMENT_PATHS = Set.of(
            "/api/member/login", "/api/member/logout", "/api/member/admin-login", "/api/mobile/auth/admin-login",
            "/api/mobile/auth/login", "/api/mobile/auth/refresh", "/api/mobile/auth/logout",
            "/api/mobile/auth/oauth/exchange"
    );
    private final JwtTokenProvider tokenProvider;
    private final JwtCookieService cookieService;
    private final RefreshTokenService refreshTokenService;
    private final MemberTokenCacheService tokenCache;
    private final OnlineUserService onlineUserService;
    private final LoginSessions sessions;
    private final SessionRenewal renewal;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            Member member = authenticateAccessToken(request);

            if (member == null)
                member = refreshAuthentication(request, response);

            if (member != null) {
                setAuthentication(member);
                // The access log runs after Spring Security clears its context. Never infer this from a header.
                request.setAttribute(VERIFIED_ROLE, member.getRole());

                if (readBearerToken(request) != null) {
                    request.setAttribute(BEARER, Boolean.TRUE);
                    onlineUserService.markMobileActive(member.getId());
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private static final String BEARER = JwtAuthenticationFilter.class.getName() + ".verifiedBearer";

    public static boolean verifiedBearer(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(BEARER));
    }

    public static Role verifiedRole(HttpServletRequest request) {
        return request.getAttribute(VERIFIED_ROLE) instanceof Role role ? role : null;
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
            if (member == null || !refreshTokenService.isSessionValid(claims.sessionId(), member.getId())) return null;
            request.setAttribute(SESSION_ID, claims.sessionId());
            request.setAttribute(ADMIN_VERIFIED_AT, claims.adminVerifiedAt());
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

            if (claims.sessionId() == null) return null;
            if (!refreshTokenService.isValid(claims.jti(), claims.memberId())) {
                refreshTokenService.rejectReuse(claims);
                return null;
            }

            Member member = loadActiveMember(claims);

            if (member == null) {
                sessions.revokeById(claims.jti());
                cookieService.clearAuthCookies(response);

                return null;
            }

            // These endpoints issue or revoke tokens themselves. Do not rotate immediately before them.
            String path = request.getRequestURI().substring(request.getContextPath().length());
            request.setAttribute(SESSION_ID, claims.sessionId());
            request.setAttribute(ADMIN_VERIFIED_AT, claims.adminVerifiedAt());

            if (TOKEN_MANAGEMENT_PATHS.contains(path) || path.startsWith("/login/oauth2/code/"))
                return member;

            var renewed = renewal.renew(member, claims, token, ClientIpResolver.resolve(request));
            // Another request may already have installed the replacement cookies.
            if (renewed.isEmpty()) return null;

            var tokens = renewed.get();
            if (!token.equals(tokens.refreshToken())) {
                cookieService.writeRefreshToken(response, tokens.refreshToken(), tokenProvider.refreshTokenDuration());
                cookieService.rememberRefreshToken(request, tokens.refreshToken());
            }
            cookieService.writeAccessToken(response, tokens.accessToken(), tokenProvider.accessTokenDuration());
            return member;
        } catch (JwtValidationException ignored) {
            cookieService.clearAuthCookies(response);

            return null;
        }
    }

    private Member loadActiveMember(TokenClaims claims) {
        Member member = tokenCache
                .findOrLoad(claims.memberId(), tokenProvider.refreshTokenDuration())
                .orElse(null);

        if (member == null || member.isAccessBlocked() || !member.getEmail().equals(claims.email())
                || !member.getRole().getValue().equals(claims.role()))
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

package spring.study.jwt.facade;

import lombok.RequiredArgsConstructor;
import spring.study.jwt.component.AdminLogin;
import spring.study.member.entity.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import spring.study.common.exception.JwtValidationException;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.component.LoginSessions;
import spring.study.jwt.component.SessionRenewal;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.MobileAuthRequest;
import spring.study.jwt.dto.MobileAuthResponse;
import spring.study.jwt.dto.MobileMemberResponse;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.entity.TokenName;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class MobileAuthFacade {
    private final AdminLogin adminLogin;
    private final LoginSessions sessions;
    private final JwtTokenProvider tokenProvider;
    private final MemberService memberService;
    private final PasswordLoginGuard passwordLoginGuard;
    private final MemberTokenCacheService tokenCache;
    private final OnlineUserService onlineUserService;
    private final RefreshTokenService refreshTokenService;
    private final SessionRenewal renewal;

    public ResponseEntity<?> me(Member member) {
        if (member == null) return error(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다");
        return ResponseEntity.ok(new MobileMemberResponse(member));
    }

    public ResponseEntity<?> login(MemberRequestDto request, String ipAddress) {
        if (request.getEmail() == null || request.getEmail().isBlank()
                || request.getPassword() == null || request.getPassword().isBlank()) {
            return error(HttpStatus.BAD_REQUEST, "이메일과 비밀번호를 입력해주세요");
        }

        try {
            Member member = passwordLoginGuard.authenticate(request.getEmail(), request.getPassword(), ipAddress);
            if (member.getRole() == Role.ADMIN) return adminLogin.mobile(member);
            member = memberService.updateLastLoginTime(member.getId());
            AuthenticationTokens tokens = sessions.startMobile(member, ipAddress);
            onlineUserService.markMobileActive(member.getId());
            return ResponseEntity.ok(new MobileAuthResponse(member, tokens));
        } catch (BadCredentialsException exception) {
            return error(HttpStatus.UNAUTHORIZED, exception.getMessage());
        } catch (DisabledException exception) {
            return error(HttpStatus.FORBIDDEN, exception.getMessage());
        }
    }

    public ResponseEntity<?> refresh(MobileAuthRequest request, String ipAddress) {
        if (request.refreshToken() == null || request.refreshToken().isBlank()) {
            return error(HttpStatus.UNAUTHORIZED, "리프레시 토큰이 없습니다");
        }
        try {
            AuthenticationTokens tokens = refresh(request.refreshToken(), ipAddress);
            return ResponseEntity.ok(Map.of(
                    "result", 1,
                    "accessToken", tokens.accessToken(),
                    "refreshToken", tokens.refreshToken(),
                    "accessTokenExpiresAt", tokens.accessTokenExpiresAt(),
                    "refreshTokenExpiresAt", tokens.refreshTokenExpiresAt()
            ));
        } catch (JwtValidationException exception) {
            return error(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다");
        }
    }

    public ResponseEntity<?> logout(MobileAuthRequest request) {
        sessions.revoke(request.refreshToken()).ifPresent(onlineUserService::markMobileInactive);

        return ResponseEntity.ok(Map.of("result", 1));
    }

    private ResponseEntity<?> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("result", -1, "message", message));
    }

    private AuthenticationTokens refresh(String refreshTokenValue, String ipAddress) {
        TokenClaims claims = tokenProvider.parse(refreshTokenValue, TokenName.REFRESH.getValue());
        if (claims.sessionId() == null) throw new JwtValidationException("Session required");
        if (!refreshTokenService.isValid(claims.jti(), claims.memberId())) {
            refreshTokenService.rejectReuse(claims);
            throw new JwtValidationException("Revoked refresh token");
        }

        Member member = tokenCache
                .findOrLoad(claims.memberId(), tokenProvider.refreshTokenDuration())
                .orElseThrow(() -> new JwtValidationException("Member not found"));
        if (member.isAccessBlocked() || !member.getEmail().equals(claims.email())
                || !member.getRole().getValue().equals(claims.role())) {
            sessions.revokeById(claims.jti());
            throw new JwtValidationException("Member access blocked");
        }

        return renewal.rotateTokens(member, claims, ipAddress)
                .orElseThrow(() -> new JwtValidationException("Could not rotate refresh token"));
    }
}

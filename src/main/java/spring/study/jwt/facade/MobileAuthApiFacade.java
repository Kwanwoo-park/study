package spring.study.jwt.facade;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import spring.study.common.exception.JwtValidationException;
import spring.study.common.service.OnlineUserService;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.component.AdminLogin;
import spring.study.jwt.component.LoginSessions;
import spring.study.jwt.component.SessionRenewal;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.MobileAuthRequest;
import spring.study.jwt.dto.MobileAuthResponse;
import spring.study.jwt.dto.MobileMemberResponse;
import spring.study.jwt.dto.MobileOAuthExchangeRequest;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.net.URI;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class MobileAuthApiFacade {
    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("google", "naver");

    private final AdminLogin adminLogin;
    private final LoginSessions sessions;
    private final MemberService memberService;
    private final PasswordLoginGuard passwordLoginGuard;
    private final JwtCookieService cookieService;
    private final MobileOAuthCodeService codeService;
    private final OnlineUserService onlineUserService;
    private final SessionRenewal renewal;

    public ResponseEntity<?> me(Member member) {
        if (member == null) return error(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다");
        return ApiResponses.object(new MobileMemberResponse(member));
    }

    public ResponseEntity<?> login(MemberRequestDto request, String ipAddress) {
        if (request.getEmail() == null || request.getEmail().isBlank()
                || request.getPassword() == null || request.getPassword().isBlank()) {
            return error(HttpStatus.BAD_REQUEST, "이메일과 비밀번호를 입력해주세요");
        }

        try {
            Member member = passwordLoginGuard.authenticate(request.getEmail(), request.getPassword(), ipAddress);
            return completeLogin(member, ipAddress);
        } catch (BadCredentialsException exception) {
            return error(HttpStatus.UNAUTHORIZED, exception.getMessage());
        } catch (DisabledException exception) {
            return error(HttpStatus.FORBIDDEN, exception.getMessage());
        }
    }

    public ResponseEntity<?> startOAuth(String provider, HttpServletResponse response) {
        if (!SUPPORTED_PROVIDERS.contains(provider)) {
            return error(HttpStatus.BAD_REQUEST, "지원하지 않는 로그인 방식입니다");
        }
        cookieService.writeMobileOAuthMarker(response);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("/oauth2/authorization/" + provider))
                .build();
    }

    public ResponseEntity<?> exchange(MobileOAuthExchangeRequest request, String ipAddress) {
        Member member = codeService.consume(request.code()).map(memberService::findById).orElse(null);
        if (member == null || member.isAccessBlocked()) {
            return error(HttpStatus.UNAUTHORIZED, "OAuth 로그인이 만료되었거나 유효하지 않습니다");
        }
        return completeLogin(member, ipAddress);
    }

    private ResponseEntity<?> completeLogin(Member member, String ipAddress) {
        if (member.getRole() == Role.ADMIN) return adminLogin.mobile(member);
        Member updated = memberService.updateLastLoginTime(member.getId());
        AuthenticationTokens tokens = sessions.startMobile(updated, ipAddress);
        onlineUserService.markMobileActive(updated.getId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new MobileAuthResponse(updated, tokens));
    }

    public ResponseEntity<?> refresh(MobileAuthRequest request, String ipAddress) {
        if (request.refreshToken() == null || request.refreshToken().isBlank()) {
            return error(HttpStatus.UNAUTHORIZED, "리프레시 토큰이 없습니다");
        }
        try {
            AuthenticationTokens tokens = refresh(request.refreshToken(), ipAddress);
            return ApiResponses.ok(Map.of(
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

        return ApiResponses.ok(Map.of("result", 1));
    }

    private ResponseEntity<?> error(HttpStatus status, String message) {
        return ApiResponses.status(status, Map.of("result", -1, "message", message));
    }

    private AuthenticationTokens refresh(String refreshTokenValue, String ipAddress) {
        TokenClaims claims = sessions.currentRefresh(refreshTokenValue)
                .orElseThrow(() -> new JwtValidationException("Inactive refresh token"));
        Member member = sessions.findMember(claims)
                .orElseThrow(() -> new JwtValidationException("Member not found"));
        if (!claims.matchesActiveMember(member)) {
            sessions.revokeById(claims.jti());
            throw new JwtValidationException("Member access blocked");
        }

        return renewal.rotateTokens(member, claims, ipAddress)
                .orElseThrow(() -> new JwtValidationException("Could not rotate refresh token"));
    }
}

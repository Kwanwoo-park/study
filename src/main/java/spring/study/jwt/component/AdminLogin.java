package spring.study.jwt.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.ClientIpResolver;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.dto.MobileAuthResponse;
import spring.study.jwt.service.JwtCookieService;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.Map;
import java.util.UUID;

/** A challenge is not a session. No admin token is issued until the bound code is consumed. */
@Component
@RequiredArgsConstructor
public class AdminLogin {
    private final RedisTemplate<String, String> redis;
    private final EmailVerificationService mail;
    private final RequestRateLimiter limits;
    private final MemberService members;
    private final LoginSessions sessions;
    private final JwtCookieService cookies;
    private final OnlineUserService online;

    public record Proof(String challenge, String code) {}

    public ResponseEntity<?> web(Member member, HttpServletResponse response) {
        cookies.adminChallenge(response, begin(member, "web"));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 0, "verificationRequired", true));
    }

    public ResponseEntity<?> mobile(Member member) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 0, "verificationRequired", true, "challenge", begin(member, "mobile"),
                "message", "관리자 이메일 인증이 필요합니다. 최신 앱에서 인증번호를 입력해 주세요."));
    }

    private String begin(Member member, String channel) {
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked()) throw invalid();
        limits.check(RateLimit.SEND_CODE, RateLimit.email(member.getEmail()));
        String id = UUID.randomUUID().toString();
        String subject = member.getId().toString();
        mail.send(EmailVerificationPurpose.ADMIN_LOGIN, subject, member.getEmail(), id);
        redis.opsForValue().set(key(channel, id), subject, EmailVerificationService.CODE_TTL);
        return id;
    }

    @Transactional
    public ResponseEntity<?> finishWeb(Proof proof, HttpServletRequest request, HttpServletResponse response) {
        String id = cookies.read(request, "study_admin_challenge");
        Member member = verify("web", id, proof.code());
        sessions.completeWeb(member, request, response, ClientIpResolver.resolve(request));
        cookies.adminChallenge(response, "");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("result", 1));
    }

    @Transactional
    public ResponseEntity<?> finishMobile(Proof proof, HttpServletRequest request) {
        Member member = verify("mobile", proof.challenge(), proof.code());
        var tokens = sessions.completeMobile(member, ClientIpResolver.resolve(request));
        online.markMobileActive(member.getId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new MobileAuthResponse(member, tokens));
    }

    private Member verify(String channel, String id, String code) {
        if (id == null || !id.matches("[a-f0-9-]{36}") || code == null || !code.matches("[0-9]{6}")) throw invalid();
        String key = key(channel, id);
        String subject = redis.opsForValue().get(key);
        if (subject == null) throw invalid();
        Member member = members.findByIdForUpdate(Long.valueOf(subject)).orElseThrow(this::invalid);
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked()) throw invalid();
        limits.check(RateLimit.VERIFY_CODE, RateLimit.email(member.getEmail()));
        mail.verifyAdminLogin(subject, member.getEmail(), code, id);
        if (!subject.equals(redis.opsForValue().getAndDelete(key))) throw invalid();
        return members.updateLastLoginTime(member.getId());
    }

    private String key(String channel, String id) { return "auth:admin:" + channel + ":" + id; }
    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "인증번호를 확인하거나 다시 로그인해 주세요.");
    }
}

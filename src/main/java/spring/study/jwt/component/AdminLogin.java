package spring.study.jwt.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.admin.service.AdminTotp;
import spring.study.common.component.ClientIpResolver;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.dto.AuthenticationTokens;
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
    private final AdminRecoveryCodes recovery;
    private final AdminTotp totp;

    public record Proof(String challenge, String code) {
        @Override public String toString() { return "Proof[redacted]"; }
    }

    public enum Options {
        EMAIL, BOTH, RECOVERY, AUTHENTICATOR, AUTHENTICATOR_BACKUP;
        public boolean emailSent() { return this == EMAIL || this == BOTH; }
        public boolean authenticator() { return this == AUTHENTICATOR || this == AUTHENTICATOR_BACKUP; }
        public boolean recoveryAvailable() { return this == BOTH || this == RECOVERY || this == AUTHENTICATOR_BACKUP; }
    }

    private record Ticket(String id, Options options) {}
    private record Verified(Member member, boolean recovered) {}

    public ResponseEntity<?> web(Member member, HttpServletResponse response) {
        cookies.adminChallenge(response, begin(member, "web").id());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 0, "verificationRequired", true));
    }

    public ResponseEntity<?> mobile(Member member) {
        Ticket ticket = begin(member, "mobile");
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 0, "verificationRequired", true, "challenge", ticket.id(),
                "authenticator", ticket.options().authenticator(),
                "emailSent", ticket.options().emailSent(), "recoveryAvailable", ticket.options().recoveryAvailable(),
                "message", "관리자 인증이 필요합니다. 최신 앱에서 인증을 완료해 주세요."));
    }

    private Ticket begin(Member member, String channel) {
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked()) throw invalid();
        String id = UUID.randomUUID().toString();
        String subject = member.getId().toString();
        boolean available = recovery.available(member.getId());
        Options options = totp.enabled(member.getId())
                ? (available ? Options.AUTHENTICATOR_BACKUP : Options.AUTHENTICATOR)
                : emailOptions(member, subject, id, available);
        // Only the latest first-factor login can finish, even when no email was delivered.
        ValueOperations<String, String> values = redis.opsForValue();
        values.set(key(channel, id), subject + ":" + options, EmailVerificationService.CODE_TTL);
        values.set(key("current", subject), binding(id, member), EmailVerificationService.CODE_TTL);
        return new Ticket(id, options);
    }

    private Options emailOptions(Member member, String subject, String id, boolean available) {
        try {
            limits.check(RateLimit.SEND_CODE, RateLimit.email(member.getEmail()));
            mail.send(EmailVerificationPurpose.ADMIN_LOGIN, subject, member.getEmail(), id);
            return available ? Options.BOTH : Options.EMAIL;
        } catch (RateLimitExceeded throttled) {
            if (!available) throw throttled;
            return Options.RECOVERY;
        } catch (EmailVerificationService.DeliveryFailure unavailable) {
            if (!available) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "인증 메일을 보낼 수 없습니다. 잠시 후 다시 로그인해 주세요.");
            return Options.RECOVERY;
        } catch (ResponseStatusException denied) {
            if (!available || (denied.getStatusCode() != HttpStatus.FORBIDDEN
                    && denied.getStatusCode() != HttpStatus.UNPROCESSABLE_CONTENT)) throw denied;
            return Options.RECOVERY;
        }
    }

    private String binding(String id, Member member) {
        return RateLimit.digest(id + ":" + member.getPassword());
    }

    public Options webOptions(String id) {
        if (id == null || !id.matches("[a-f0-9-]{36}")) return null;
        String value = redis.opsForValue().get(key("web", id));
        if (value == null || !value.contains(":")) return null;
        return Options.valueOf(value.substring(value.indexOf(':') + 1));
    }

    @Transactional
    public ResponseEntity<?> finishWeb(Proof proof, HttpServletRequest request, HttpServletResponse response) {
        String id = cookies.read(request, "study_admin_challenge");
        Verified login = verify("web", id, proof.code());
        sessions.completeWeb(login.member(), request, response, ClientIpResolver.resolve(request));
        cookies.adminChallenge(response, "");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("result", 1, "recovered", login.recovered()));
    }

    @Transactional
    public ResponseEntity<?> finishMobile(Proof proof, HttpServletRequest request) {
        Member member = verify("mobile", proof.challenge(), proof.code()).member();
        AuthenticationTokens tokens = sessions.completeMobile(member, ClientIpResolver.resolve(request));
        online.markMobileActive(member.getId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new MobileAuthResponse(member, tokens));
    }

    private Verified verify(String channel, String id, String code) {
        if (id == null || !id.matches("[a-f0-9-]{36}") || code == null || code.length() > 64) throw invalid();
        String key = key(channel, id);
        ValueOperations<String, String> values = redis.opsForValue();
        String saved = values.get(key);
        if (saved == null || !saved.contains(":")) throw invalid();
        String subject = saved.substring(0, saved.indexOf(':'));
        Options options = Options.valueOf(saved.substring(saved.indexOf(':') + 1));
        Member member = members.findByIdForUpdate(Long.valueOf(subject)).orElseThrow(this::invalid);
        if (member.getRole() != Role.ADMIN || member.isAccessBlocked()
                || options.authenticator() != totp.enabled(member.getId())
                || !binding(id, member).equals(values.get(key("current", subject)))) throw invalid();
        // The member row stays locked across the check and any failure recorded below, on both channels.
        String account = RateLimit.member(member.getId());
        limits.requireAvailable(RateLimit.ADMIN_VERIFY, account);
        boolean recovered = !code.matches("[0-9]{6}");
        try {
            verifyCode(member, options, id, code, recovered);
        } catch (ResponseStatusException error) {
            if (error.getStatusCode() == HttpStatus.BAD_REQUEST) limits.check(RateLimit.ADMIN_VERIFY, account);
            throw error;
        }
        if (!saved.equals(values.getAndDelete(key))) throw invalid();
        return new Verified(members.updateLastLoginTime(member.getId()), recovered);
    }

    private void verifyCode(Member member, Options options, String id, String code, boolean recovered) {
        if (recovered) {
            if (!options.recoveryAvailable() || !recovery.recover(member, code)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "사용하지 않은 복구 코드를 확인해 주세요.");
            }
        } else if (options.authenticator()) {
            AdminTotp.Verification result = totp.verify(member.getId(), code);
            if (result == AdminTotp.Verification.ALREADY_USED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "이미 사용했거나 지난 번호입니다. 이 화면에서 인증 앱의 번호가 바뀌면 새 6자리를 입력해 주세요.");
            }
            if (result != AdminTotp.Verification.ACCEPTED) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증 앱에 표시된 현재 번호 6자리를 확인해 주세요.");
            }
        } else {
            if (!options.emailSent()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "복구 코드를 입력해 주세요.");
            mail.verifyAdminLogin(member.getId().toString(), member.getEmail(), code, id);
        }
    }

    private String key(String channel, String id) { return "auth:admin:" + channel + ":" + id; }
    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "코드를 확인하거나 다시 로그인해 주세요.");
    }
}

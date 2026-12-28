package spring.study.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.component.Totp;
import spring.study.admin.entity.AdminAuthenticator;
import spring.study.admin.repository.AdminAuthenticatorRepository;
import spring.study.common.component.RateLimit;
import spring.study.member.dto.AdminRoleRemoved;
import spring.study.member.dto.PasswordChangedEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminTotp {
    private final AdminAuthenticatorRepository devices;
    private final StringRedisTemplate redis;
    private final Totp totp;

    public record Enrollment(String manualKey) {
        @Override public String toString() { return "Enrollment[redacted]"; }
    }

    public boolean configured() { return totp.configured(); }
    public boolean enabled(Long id) { return devices.existsById(id); }

    private String pending(Long id) { return "auth:admin:setup:" + id; }

    @Transactional(propagation = Propagation.MANDATORY)
    public Enrollment begin(Long id, String session) {
        Totp.Setup setup = totp.generate(id);
        redis.opsForValue().set(pending(id), RateLimit.digest(session) + ":" + setup.encrypted(), Duration.ofMinutes(5));
        return new Enrollment(setup.manualKey());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void confirm(Long id, String session, String code) {
        String setup = redis.opsForValue().get(pending(id));
        String prefix = RateLimit.digest(session) + ":";
        if (setup == null || !setup.startsWith(prefix))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "등록 시간이 지났습니다. 처음부터 다시 시도하세요.");
        String encrypted = setup.substring(prefix.length());
        long step = totp.match(id, encrypted, code, Instant.now());
        if (step < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증 앱의 현재 6자리 번호를 확인하세요.");
        devices.save(new AdminAuthenticator(id, encrypted, step));
        clearChallenges(id);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void disable(Long id) {
        if (!enabled(id)) throw new ResponseStatusException(HttpStatus.CONFLICT, "등록된 인증 앱이 없습니다.");
        devices.deleteById(id);
        clearChallenges(id);
    }

    public enum Verification { ACCEPTED, INVALID, ALREADY_USED }

    // The caller holds the member lock. A failed login rolls the counter back with the session.
    @Transactional(propagation = Propagation.MANDATORY)
    public Verification verify(Long id, String input) {
        AdminAuthenticator device = devices.findById(id).orElse(null);
        if (device == null) return Verification.INVALID;
        String encrypted = device.getCiphertext();
        long step = totp.match(id, encrypted, input, Instant.now());
        if (step < 0) return Verification.INVALID;
        return devices.advance(id, encrypted, step) == 1 ? Verification.ACCEPTED : Verification.ALREADY_USED;
    }

    private void clearChallenges(Long id) {
        redis.delete(List.of(pending(id), "auth:admin:current:" + id));
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void passwordChanged(PasswordChangedEvent event) {
        clearChallenges(event.memberId());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void roleRemoved(AdminRoleRemoved event) {
        devices.deleteById(event.memberId());
        clearChallenges(event.memberId());
    }
}

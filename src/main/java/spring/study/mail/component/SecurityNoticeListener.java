package spring.study.mail.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.common.component.RateLimit;
import spring.study.jwt.dto.SecurityNotice;
import spring.study.mail.entity.SecurityMail.Kind;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.jwt.service.JwtCookieService;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityNoticeListener {
    private final SecurityMailQueue queue;
    private final RedisTemplate<String, String> redis;
    private final JwtCookieService cookies;
    @TransactionalEventListener(fallbackExecution = true)
    public void onNotice(SecurityNotice event) {
        Kind kind = event.client() == null ? Kind.PASSWORD : "WEB".equals(event.client()) ? Kind.NEW_BROWSER : Kind.NEW_APP;
        if (kind == Kind.PASSWORD) {
            enqueue(event.memberId(), kind, null);
            return;
        }
        String marker;
        try {
            marker = firstLogin(event);
        } catch (RuntimeException unavailable) {
            // Prefer a duplicate notification to suppressing an unknown login.
            enqueue(event.memberId(), kind, null);
            return;
        }
        if (marker != null) enqueue(event.memberId(), kind, marker);
    }

    private void enqueue(Long owner, Kind kind, String marker) {
        try {
            queue.enqueue(owner, kind);
        } catch (RuntimeException failure) {
            log.warn("Could not queue security notification kind={}", kind);
            if (marker != null) {
                try { redis.delete(marker); }
                catch (RuntimeException unavailable) { log.warn("Device marker unavailable"); }
            }
        }
    }

    // This identifier only suppresses duplicate notifications. It never grants access.
    private String firstLogin(SecurityNotice event) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context)) return null;
        boolean web = "WEB".equals(event.client());
        String device = web ? cookies.read(context.getRequest(), "study_browser")
                : context.getRequest().getHeader("X-Study-Device");
        boolean knownFormat = device != null && device.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        if (!knownFormat) device = web ? UUID.randomUUID().toString() : "legacy";
        if (web && context.getResponse() != null) cookies.rememberDevice(context.getResponse(), device);
        Duration ttl = web || knownFormat ? Duration.ofDays(180) : Duration.ofMinutes(15);
        String key = "security:device:" + RateLimit.digest(event.memberId() + ":" + event.client() + ":" + device);
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, "1", ttl)) ? key : null;
    }

    @TransactionalEventListener
    public void onRecovery(AdminRecoveryCodes.Notice event) {
        log.info("Admin recovery action={} memberId={}", event.action(), event.memberId());
        enqueue(event.memberId(), Kind.valueOf(event.action().name()), null);
    }
}

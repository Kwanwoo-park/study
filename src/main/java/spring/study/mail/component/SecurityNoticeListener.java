package spring.study.mail.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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

    // Synchronous publication joins the account transaction. Only the SMTP worker runs later.
    @EventListener
    public void onNotice(SecurityNotice event) {
        Kind kind = event.client() == null ? Kind.PASSWORD : "WEB".equals(event.client()) ? Kind.NEW_BROWSER : Kind.NEW_APP;
        Device device = null;
        if (kind != Kind.PASSWORD) {
            try {
                device = device(event);
                if (device != null && Boolean.TRUE.equals(redis.hasKey(device.key()))) return;
            } catch (RuntimeException unavailable) {
                // Prefer a duplicate notice if the marker store is unavailable.
                device = null;
            }
        }
        queue.enqueue(event.memberId(), kind);
        if (device != null) rememberAfterCommit(device);
    }

    private record Device(String key, Duration ttl) {}

    private void rememberAfterCommit(Device device) {
        TransactionSynchronization marker = new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    redis.opsForValue().setIfAbsent(device.key(), "1", device.ttl());
                } catch (RuntimeException unavailable) {
                    log.warn("Device marker unavailable");
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(marker);
        else marker.afterCommit();
    }

    // This identifier only suppresses duplicate notifications. It never grants access.
    private Device device(SecurityNotice event) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context)) return null;
        boolean web = "WEB".equals(event.client());
        String device = web ? cookies.read(context.getRequest(), "study_browser")
                : context.getRequest().getHeader("X-Study-Device");
        boolean knownFormat = device != null && device.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
        if (!knownFormat) device = web ? UUID.randomUUID().toString() : "legacy";
        if (web && context.getResponse() != null) cookies.rememberDevice(context.getResponse(), device);
        Duration ttl = web || knownFormat ? Duration.ofDays(180) : Duration.ofMinutes(15);
        String key = "security:device:" + RateLimit.digest(event.memberId() + ":" + event.client() + ":" + device);
        return new Device(key, ttl);
    }

    @TransactionalEventListener
    public void auditRecovery(AdminRecoveryCodes.Notice event) {
        log.info("Admin recovery action={} memberId={}", event.action(), event.memberId());
    }

    @EventListener
    public void onRecovery(AdminRecoveryCodes.Notice event) {
        queue.enqueue(event.memberId(), Kind.valueOf(event.action().name()));
    }
}

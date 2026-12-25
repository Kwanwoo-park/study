package spring.study.mail.component;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import spring.study.common.component.RateLimit;
import spring.study.jwt.dto.SecurityNotice;
import spring.study.jwt.service.JwtCookieService;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityNoticeListener {
    private final JavaMailSender sender;
    private final RedisTemplate<String, String> redis;
    private final JwtCookieService cookies;
    private final ThreadPoolExecutor deliveries = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), task -> {
                Thread thread = new Thread(task, "security-mail");
                thread.setDaemon(true);
                return thread;
            });

    @Value("${naver.id}")
    private String from;

    @PreDestroy
    void shutdown() {
        deliveries.shutdown();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onNotice(SecurityNotice event) {
        String key = null;
        try {
            if (event.client() != null) {
                key = firstLogin(event);
                if (key == null) return;
            }
            String marker = key;
            deliveries.execute(() -> deliver(event, marker));
        } catch (RuntimeException unavailable) {
            retryLater(key);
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

    private void deliver(SecurityNotice event, String marker) {
        try {
            var message = new SimpleMailMessage();
            message.setFrom(from.contains("@") ? from : from + "@naver.com");
            message.setTo(event.email());
            boolean changed = event.client() == null;
            message.setSubject(changed ? "계정 비밀번호가 변경되었습니다" : "새로운 기기에서 로그인했습니다");
            String details = changed ? "비밀번호 변경으로 모든 기기의 기존 로그인을 종료했습니다."
                    : ("WEB".equals(event.client()) ? "새 웹 브라우저" : "새 앱 기기") + "에서 로그인했습니다.";
            message.setText(details + "\n본인이 아니라면 사이트에 직접 접속해 즉시 비밀번호를 변경하고 로그인 기기를 확인해 주세요.");
            sender.send(message);
        } catch (RuntimeException unavailable) {
            retryLater(marker);
        }
    }

    private void retryLater(String marker) {
        log.warn("Security notification could not be delivered");
        if (marker != null) {
            try {
                redis.delete(marker);
            } catch (RuntimeException ignored) {
                // The marker also expires automatically.
            }
        }
    }
}

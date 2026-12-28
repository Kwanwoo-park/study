package spring.study.mail.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.mail.entity.SecurityMail;
import spring.study.mail.repository.SecurityMailRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@RequiredArgsConstructor
@Slf4j
public class SecurityMailQueue {
    private static final long[] BACKOFF = {60, 300, 900, 3600};
    private final SecurityMailRepository jobs;
    private final JavaMailSender sender;
    private final AtomicBoolean active = new AtomicBoolean();
    private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "security-mail");
        thread.setDaemon(true);
        return thread;
    });

    @Value("${naver.id}")
    private String from;

    // No OTP, recovery code, address, message content or login credential in the durable queue.
    @Transactional
    public void enqueue(Long memberId, SecurityMail.Kind kind) {
        jobs.save(new SecurityMail(memberId, kind));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enqueueSpike(java.util.List<Long> administrators) {
        jobs.saveAll(administrators.stream().map(id -> new SecurityMail(id, SecurityMail.Kind.SPIKE)).toList());
    }

    @Transactional(readOnly = true)
    public long failedCount() {
        return jobs.countByDueAtIsNull();
    }

    @Scheduled(fixedDelay = 5000)
    public void dispatch() {
        if (!active.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                for (SecurityMail job : jobs.findFirst25ByDueAtLessThanEqualOrderByDueAtAscIdAsc(Instant.now())) deliver(job);
            } catch (RuntimeException error) {
                log.warn("Security mail queue temporarily unavailable");
            } finally {
                active.set(false);
            }
        });
    }

    void deliver(SecurityMail job) {
        Instant now = Instant.now();
        String lease = UUID.randomUUID().toString();
        if (jobs.claim(job.getId(), job.getAttempts(), now, lease, now.plusSeconds(180)) != 1) return;
        if (job.getAttempts() > BACKOFF.length || job.getCreatedAt().isBefore(now.minus(Duration.ofDays(1)))) {
            jobs.retry(job.getId(), lease, null);
            return;
        }
        try {
            Member member = jobs.findRecipient(job.getId(), lease).orElse(null);
            boolean alert = job.getKind() == SecurityMail.Kind.SPIKE;
            if (member != null && (!alert || member.getRole() == Role.ADMIN && !member.isAccessBlocked())) {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(from.contains("@") ? from : from + "@naver.com");
                message.setTo(member.getEmail());
                message.setSubject("Kwanwoo Study 보안 알림");
                String time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul")).format(job.getCreatedAt());
                message.setText(time + " (한국 시간)\n" + job.getKind().text +
                        (alert ? "" : "\n본인이 아니라면 사이트에 직접 접속해 비밀번호를 변경하고 로그인 기기를 확인해 주세요."));
                sender.send(message);
            }
        } catch (RuntimeException failure) {
            Instant next = job.getAttempts() < BACKOFF.length ? Instant.now().plusSeconds(BACKOFF[job.getAttempts()]) : null;
            jobs.retry(job.getId(), lease, next);
            log.warn("Security mail delivery failed jobId={} final={}", job.getId(), next == null);
            return;
        }
        jobs.complete(job.getId(), lease);
    }

    @Scheduled(fixedDelay = 3600000)
    public void cleanup() { jobs.clean(Instant.now().minus(Duration.ofDays(7))); }

    @PreDestroy
    public void shutdown() { worker.shutdown(); }
}

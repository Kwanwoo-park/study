package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import spring.study.admin.service.LoginMonitor;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

@Service
@RequiredArgsConstructor
@Slf4j
public class LoginSecurityFacade {
    private final LoginMonitor monitor;
    private final MemberService members;
    private final SecurityMailQueue notices;

    public record Overview(LoginMonitor.Snapshot stats, long failedMail) {}

    public Overview overview() {
        return new Overview(monitor.snapshot(), notices.failedCount());
    }

    // Acknowledge the Redis alert only after the recipient batch commits.
    @EventListener(LoginMonitor.Spike.class)
    @Scheduled(fixedDelay = 30000)
    public void retrySpike() {
        try {
            monitor.claimSpike().ifPresent(alert -> {
                var recipients = members.findAdministrators().stream()
                        .filter(member -> !member.isAccessBlocked()).map(Member::getId).toList();
                notices.enqueueSpike(recipients);
                monitor.completeSpike(alert);
            });
        } catch (RuntimeException unavailable) {
            log.warn("Login alert queue unavailable, will retry");
        }
    }
}

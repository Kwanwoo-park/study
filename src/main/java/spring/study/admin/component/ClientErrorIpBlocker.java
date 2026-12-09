package spring.study.admin.component;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.repository.ClientErrorIpAttemptRepository;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.TransactionRunner;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class ClientErrorIpBlocker {
    private static final Duration WINDOW = Duration.ofHours(24);

    private final ClientErrorIpAttemptRepository attempts;
    private final IpBlockService blocks;
    private final TransactionRunner transactions;

    public void record(String address, Instant occurredAt) {
        record(address, occurredAt, null, null);
    }

    public void record(String address, Instant occurredAt, String path, Integer status) {
        if (blocks.isBlocked(address)) return;

        try {
            transactions.write(() -> {
                attempts.ensureAttempt(address);
                var attempt = attempts.findAttemptForUpdate(address);
                Instant previous = attempt.getLastErrorAt();
                if (previous != null && Duration.between(previous, occurredAt).abs().compareTo(WINDOW) <= 0) {
                    blocks.blockForClientErrors(address, path, status);
                } else {
                    attempt.record(occurredAt);
                }
                return null;
            });
        } catch (DataIntegrityViolationException concurrentBlock) {
            if (!blocks.isBlocked(address)) throw concurrentBlock;
        }
    }

    @Transactional
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteExpiredAttempts() {
        attempts.deleteExpired(Instant.now().minus(WINDOW));
    }
}

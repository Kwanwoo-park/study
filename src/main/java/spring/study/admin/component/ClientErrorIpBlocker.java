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
        evaluate(address, occurredAt, null, null, null);
    }

    public String evaluate(String address, Instant occurredAt, String path, Integer status, String exclusion) {
        if (blocks.isBlocked(address)) return "이미 차단된 IP";

        try {
            return transactions.write(() -> {
                attempts.ensureAttempt(address);
                var attempt = attempts.findAttemptForUpdate(address);
                Instant previous = attempt.getLastErrorAt();
                Instant comparison = attempt.getComparisonAt() == null ? previous : attempt.getComparisonAt();
                String old = repeated(comparison, occurredAt) ? "차단 기준 충족" : "1회 집계";
                attempt.observe(occurredAt);

                String current;
                if (exclusion != null) {
                    current = "제외 (" + exclusion + ")";
                } else if (repeated(previous, occurredAt)) {
                    blocks.blockForClientErrors(attempt, path, status);
                    current = "영구 차단 (24시간 내 2회)";
                } else {
                    attempt.record(occurredAt, path, status);
                    current = "1회 집계 (차단 대상 4xx)";
                }
                return "현재 " + current + " · 이전 기준 " + old;
            });
        } catch (DataIntegrityViolationException concurrentBlock) {
            if (!blocks.isBlocked(address)) throw concurrentBlock;
            return "이미 차단된 IP";
        }
    }

    private boolean repeated(Instant previous, Instant time) {
        return previous != null && Duration.between(previous, time).abs().compareTo(WINDOW) <= 0;
    }

    @Transactional
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteExpiredAttempts() {
        attempts.deleteExpired(Instant.now().minus(WINDOW));
    }
}

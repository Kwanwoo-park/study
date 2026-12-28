package spring.study.admin.dto;

import java.time.Instant;

/** Only aggregate metadata is exposed outside the code store. */
public interface RecoveryCodeStatus {
    long getRemaining();
    Instant getIssuedAt();
    Instant getLastUsedAt();
}

package spring.study.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "client_error_ip_attempt", indexes = @Index(name = "idx_client_error_ip_attempt_time", columnList = "last_error_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClientErrorIpAttempt {
    @Id
    @Column(name = "ip_address", length = 45, updatable = false)
    private String ipAddress;

    @Column(name = "last_error_at")
    private Instant lastErrorAt;

    public void record(Instant occurredAt) {
        if (lastErrorAt == null || occurredAt.isAfter(lastErrorAt)) lastErrorAt = occurredAt;
    }
}

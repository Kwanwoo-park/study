package spring.study.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

@Getter
@NoArgsConstructor
@Entity
@DynamicUpdate
@Table(name = "system_incident",
        indexes = @Index(name = "idx_system_incident_open_request",
                columnList = "acknowledged, http_status, request_method, request_path, request_ip"),
        uniqueConstraints = @UniqueConstraint(name = "uk_system_incident_open_key", columnNames = "open_key"))
public class SystemIncident {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    private LocalDateTime firstAt;

    @Column(name = "occurrence_count", nullable = false)
    private long occurrenceCount;

    @Column(name = "request_method", nullable = false, length = 10)
    private String requestMethod;

    @Column(name = "request_path", nullable = false, length = 500)
    private String requestPath;

    @Column(name = "request_ip", length = 45)
    private String requestIp;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "exception_type", nullable = false, length = 255)
    private String exceptionType;

    @Column(name = "error_message", nullable = false, length = 1000)
    private String errorMessage;

    @Column(name = "block_decision", length = 160)
    private String blockDecision;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean acknowledged;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "open_key", length = 64)
    private String openKey;

    @Builder
    public SystemIncident(LocalDateTime occurredAt, String requestMethod, String requestPath, String requestIp,
                          int httpStatus, String exceptionType, String errorMessage, String openKey, String blockDecision) {
        this.firstAt = occurredAt;
        this.occurredAt = occurredAt;
        this.requestMethod = requestMethod;
        this.requestPath = requestPath;
        this.requestIp = requestIp;
        this.httpStatus = httpStatus;
        this.exceptionType = exceptionType;
        this.errorMessage = errorMessage;
        this.blockDecision = blockDecision;
        this.occurrenceCount = 1L;
        this.openKey = openKey;
    }

    public void acknowledge(LocalDateTime time) {
        acknowledged = true;
        acknowledgedAt = time;
        openKey = null;
    }
}

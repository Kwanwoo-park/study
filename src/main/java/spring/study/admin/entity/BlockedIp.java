package spring.study.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "blocked_ip")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BlockedIp {
    @Id
    @Column(name = "ip_address", length = 45, updatable = false)
    private String ipAddress;

    @Column(name = "blocked_at", nullable = false)
    private LocalDateTime blockedAt;

    @Column(name = "blocked_by_member_id")
    private Long blockedByMemberId;

    @Column(length = 32)
    private String rule;

    @Column(length = 500, updatable = false)
    private String requestPath;

    @Column(updatable = false)
    private Integer httpStatus;

    private LocalDateTime firstErrorAt;
    @Column(length = 500)
    private String firstErrorPath;
    private Integer firstErrorStatus;

    // Earlier deployments also wrote automatic denials into this table. Unknown rules stay enforced.
    public boolean historical() {
        return blockedByMemberId == null && ("REPEATED_4XX".equals(rule) || "LOGIN_FAILURES".equals(rule));
    }

    public void confirmManualBlock(Long administratorId) {
        if (!historical()) throw new IllegalStateException("이미 차단된 IP입니다.");
        blockedAt = LocalDateTime.now();
        blockedByMemberId = administratorId;
        rule = "MANUAL";
    }

    public BlockedIp(String ipAddress, Long blockedByMemberId) {
        this(ipAddress, blockedByMemberId, "MANUAL", null, null);
    }

    public BlockedIp(String ipAddress, Long blockedByMemberId, String rule, String requestPath, Integer httpStatus) {
        this.ipAddress = ipAddress;
        this.blockedAt = LocalDateTime.now();
        this.blockedByMemberId = blockedByMemberId;
        this.rule = rule;
        this.requestPath = requestPath;
        this.httpStatus = httpStatus;
    }
}

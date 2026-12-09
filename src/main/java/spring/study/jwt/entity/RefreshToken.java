package spring.study.jwt.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;

@Getter
@Entity
@Table(
        name = "refresh_token",
        indexes = {
                @Index(name = "idx_refresh_token_member_id", columnList = "member_id"),
                @Index(name = "idx_refresh_token_expires_at", columnList = "expires_at")
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {
    @Id
    @Column(length = 36, nullable = false, updatable = false)
    private String jti;

    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "session_id", length = 36, unique = true)
    private String sessionId;

    @Column(length = 16)
    private String client;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    public RefreshToken(String jti, Long memberId, Duration ttl) {
        this(jti, memberId, ttl, null);
    }

    public RefreshToken(String jti, Long memberId, Duration ttl, String ipAddress) {
        this(jti, memberId, ttl, ipAddress, null, null);
    }

    public RefreshToken(String jti, Long memberId, Duration ttl, String ipAddress, String sessionId, String client) {
        this.jti = jti;
        this.memberId = memberId;
        this.expiresAt = Instant.now().plus(ttl);
        this.ipAddress = ipAddress;
        this.sessionId = sessionId;
        this.client = client;
        this.lastSeenAt = Instant.now();
    }
}

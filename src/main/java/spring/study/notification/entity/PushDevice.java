package spring.study.notification.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "push_device", indexes = @Index(name = "idx_push_device_member", columnList = "member_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushDevice {
    @Id @Column(length = 36)
    private String id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Platform platform;

    @Column(nullable = false, length = 512)
    private String token;

    @Column(length = 36)
    private String sessionId;

    public PushDevice(String id, Long memberId, Platform platform, String token, String sessionId) {
        this.id = id;
        this.memberId = memberId;
        this.platform = platform;
        this.token = token;
        this.sessionId = sessionId;
    }

    @Column(name = "supports_actions", nullable = false, columnDefinition = "boolean default false")
    private boolean supportsActions;

    public PushDevice withActions(boolean enabled) {
        supportsActions = enabled;
        return this;
    }

    public enum Platform { ANDROID, IOS, MACOS }
}

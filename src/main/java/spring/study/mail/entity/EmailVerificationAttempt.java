package spring.study.mail.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "email_verification_attempt")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerificationAttempt {
    @Id
    @Column(name = "email_digest", length = 64, updatable = false)
    private String emailDigest;

    @Column(name = "blocked_at")
    private Instant blockedAt;

    @Column(name = "blocked_email", length = 254)
    private String blockedEmail;
}

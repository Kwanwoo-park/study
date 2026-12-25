package spring.study.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "admin_authenticator")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuthenticator {
    @Id @Column(name = "member_id")
    private Long memberId;
    @Column(name = "encrypted_secret", nullable = false, length = 128)
    private String ciphertext;
    @Column(name = "last_step", nullable = false)
    private long lastStep;

    public AdminAuthenticator(Long memberId, String ciphertext, long lastStep) {
        this.memberId = memberId;
        this.ciphertext = ciphertext;
        this.lastStep = lastStep;
    }
}

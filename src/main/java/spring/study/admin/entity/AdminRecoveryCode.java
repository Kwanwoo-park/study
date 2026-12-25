package spring.study.admin.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.Instant;

@Entity
@Table(name = "admin_recovery_code", indexes = @Index(name = "ix_admin_recovery_member", columnList = "member_id,used_at"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminRecoveryCode {
    @Id
    @Column(name = "code_hash", length = 64, nullable = false)
    private String codeHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "used_at")
    private Instant usedAt;

    public AdminRecoveryCode(Member member, String codeHash, Instant issuedAt) {
        this.member = member;
        this.codeHash = codeHash;
        this.issuedAt = issuedAt;
    }
}

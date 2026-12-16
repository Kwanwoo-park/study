package spring.study.memo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;

/** A withdrawal must not leave abandoned, non-expiring Redis drafts. No memo body is copied. */
@Entity
@Table(name = "memo_draft_cleanup", indexes = @Index(name = "idx_memo_cleanup_due", columnList = "due_at,id"))
@Getter
@NoArgsConstructor
public class MemoDraftCleanup {
    @Id private Long id;
    @Column(name = "owner_id", nullable = false) private long ownerId;
    @Column(name = "due_at", nullable = false) private Instant dueAt;

    public MemoDraftCleanup(Long id, long ownerId) {
        this.id = id;
        this.ownerId = ownerId;
        this.dueAt = Instant.now();
    }
}

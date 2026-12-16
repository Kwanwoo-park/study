package spring.study.memo.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.LocalDateTime;

@Entity
@Table(name = "memo_revision", indexes = @Index(name = "idx_memo_revision", columnList = "memo_id,id"))
public class MemoRevision {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "memo_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Memo memo;
    @Column(length = 120, nullable = false)
    private String title;
    @Column(columnDefinition = "LONGTEXT", nullable = false)
    private String content;
    private LocalDateTime savedAt;
}

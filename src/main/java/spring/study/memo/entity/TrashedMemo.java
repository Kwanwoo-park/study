package spring.study.memo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoResponseDto;

import java.time.LocalDateTime;

@Entity
@Table(name = "trashed_memo", indexes = @Index(columnList = "expires_at"))
@Getter
@NoArgsConstructor
public class TrashedMemo {
    @Id private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id") @OnDelete(action = OnDeleteAction.CASCADE)
    private Member owner;
    @Column(nullable = false, length = 120) private String title;
    @Column(nullable = false, columnDefinition = "LONGTEXT") private String content;
    private boolean pinned;
    @Column(length = 20) private String color;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;

    public TrashedMemo(Member owner, MemoResponseDto snapshot) {
        id = snapshot.id();
        this.owner = owner;
        title = snapshot.title();
        content = snapshot.content();
        pinned = snapshot.pinned();
        color = snapshot.color().name();
        expiresAt = ServiceTime.now().plusDays(30);
    }

    public Memo restore() {
        return Memo.builder().owner(owner).title(title).content(content)
                .color(MemoColor.valueOf(color)).pinned(pinned).build();
    }
}

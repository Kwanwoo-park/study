package spring.study.studio;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import java.time.LocalDateTime;

/** A member's unique selection for an object. Object keys are scoped by kind. */
@Entity
@Table(name = "member_mark", uniqueConstraints = @UniqueConstraint(columnNames = {"owner_id","kind","target_key"}),
        indexes = @Index(name = "idx_mark_target", columnList = "kind,target_key"))
@Getter @NoArgsConstructor
public class MemberMark {
    public enum Kind { VIDEO_LIKE, BOARD_EMOJI, CHAT_EMOJI, MUTE, MEMO_FOLDER, ROOM_PIN, ROOF_INVITE, CHAT_SAVE, VIDEO_NOTE, HOME_LAYOUT }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id") @OnDelete(action = OnDeleteAction.CASCADE)
    private Member owner;
    @Enumerated(EnumType.STRING) @Column(length = 30, columnDefinition = "varchar(30)") private Kind kind;
    @Column(name = "target_key", length = 160) private String target;
    @Column(length = 500) private String label;
    private LocalDateTime changedAt;

    MemberMark(Member owner, Kind kind, String target, String label) {
        this.owner = owner;
        this.kind = kind;
        this.target = target;
        change(label);
    }

    void change(String value) {
        label = value;
        changedAt = LocalDateTime.now();
    }
}

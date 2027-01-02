package spring.study.notification.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import spring.study.common.entity.BasetimeEntity;
import spring.study.member.entity.Member;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@NoArgsConstructor
@Entity
@Table(indexes = {
        @Index(name = "idx_notification_member_history", columnList = "member_id,updateTime,id"),
        @Index(name = "idx_notification_member_unread", columnList = "member_id,readStatus,notiGroup")
})
@Getter
@Setter
public class Notification extends BasetimeEntity implements Serializable {
    @Serial
    private static final long serialVersionUID = 3L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    private String message;

    @NotNull
    private Status readStatus;

    // A migrated READ row without a timestamp was read before history snapshots were introduced.
    @Column(name = "read_at")
    private LocalDateTime readAt;

    @NotNull
    private Group notiGroup;

    private String url;

    @Column(name = "target_id", length = 80)
    private String targetId;

    @Column(name = "comment_id")
    private Long commentId;

    @Column(name = "reply_id")
    private Long replyId;

    @JoinColumn(name = "member_id")
    @ManyToOne
    private Member member;

    @Builder
    public Notification(Long id, String message, Status readStatus, Group notiGroup, String url, Member member) {
        this.id = id;
        this.message = message;
        this.readStatus = readStatus;
        this.notiGroup = notiGroup;
        this.url = url;
        this.member = member;
    }

    public void addMember(Member member) {
        if (member.getNotifications().contains(this)) {
            return;
        }

        member.getNotifications().add(this);
    }

    public void changeToRead(LocalDateTime readAt) {
        if (readStatus == Status.READ) return;
        this.readStatus = Status.READ;
        this.readAt = readAt;
    }

    public void updateUnread(String message, String url) {
        this.message = message;
        this.targetId = null;
        this.url = url;
        this.readStatus = Status.UNREAD;
        this.readAt = null;
    }
}

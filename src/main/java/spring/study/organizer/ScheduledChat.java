package spring.study.organizer;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "scheduled_chat", indexes = @Index(columnList = "send_at"))
@NoArgsConstructor
@Getter
public class ScheduledChat {
    @Id @Column(length = 36) private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id") @OnDelete(action = OnDeleteAction.CASCADE)
    private Member owner;
    @Column(name = "room_code", nullable = false, length = 128)
    private String room;
    private String body;
    @Column(name = "send_at") private LocalDateTime sendAt;
    private int attempts;
    private boolean failed;

    public ScheduledChat(Member owner, String room, String body, LocalDateTime sendAt) {
        this.id = UUID.randomUUID().toString();
        this.owner = owner;
        this.room = room;
        this.body = body;
        this.sendAt = sendAt;
    }

    public void retry(LocalDateTime now) {
        if (++attempts >= 5) failed = true;
        else sendAt = now.plusMinutes(attempts);
    }

    public void fail() { failed = true; }
}

package spring.study.playground.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;

@Entity
@Table(name = "playground_message")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlaygroundMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Column(name = "display_name", nullable = false, length = 48)
    private String displayName;

    @Column(nullable = false, length = 180)
    private String body;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    public PlaygroundMessage(Member member, String displayName, String body) {
        this.member = member;
        this.displayName = displayName;
        this.body = body;
        this.sentAt = LocalDateTime.now();
    }
}

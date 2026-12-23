package spring.study.studio.activity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.time.LocalDate;

@Entity
@Table(name = "daily_challenge", indexes = @Index(name = "idx_challenge_owner", columnList = "owner_id,id"))
public class DailyChallenge {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    Member owner;
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "room_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    ChatRoom room;

    @Column(length = 36, nullable = false, unique = true) String code;
    @Column(length = 80, nullable = false) String title;
    @Column(length = 240, nullable = false) String goal;
    LocalDate starts;
    LocalDate ends;
    @Column(length = 7) String weekdays;
    boolean linkOpen;
    LocalDate closedOn;
    boolean closed;
}

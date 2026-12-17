package spring.study.studio.social;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatPoll;
import spring.study.member.entity.Member;

@Entity
@Table(name = "meeting_attendance", uniqueConstraints = @UniqueConstraint(columnNames = {"poll_id", "member_id"}))
public class MeetingAttendance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "poll_id") @OnDelete(action = OnDeleteAction.CASCADE) ChatPoll poll;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id") @OnDelete(action = OnDeleteAction.CASCADE) Member member;
    @Column(length = 8, nullable = false) String answer;
}

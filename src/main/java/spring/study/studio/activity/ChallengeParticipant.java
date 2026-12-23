package spring.study.studio.activity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDate;

@Entity
@Table(name = "challenge_participant",
        indexes = @Index(name = "idx_participant_member", columnList = "member_id,active"),
        uniqueConstraints = @UniqueConstraint(name = "uk_participant", columnNames = {"challenge_id","member_id"}))
public class ChallengeParticipant {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "challenge_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    DailyChallenge challenge;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    Member member;

    LocalDate joined;
    boolean active;
    @Column(length = 5) String remindTime;
    LocalDate remindedOn;
}

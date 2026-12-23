package spring.study.studio.activity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDate;

@Entity
@Table(name = "challenge_check",
        uniqueConstraints = @UniqueConstraint(name = "uk_daily_check", columnNames = {"participant_id","checked_on"}))
public class ChallengeCheck {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "participant_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    ChallengeParticipant participant;

    LocalDate checkedOn;
    int runLength;
    @Column(length = 160, nullable = false) String note;
    Long boardId;
}

package spring.study.game.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDate;

@Entity
@Table(name = "weekly_game_score", uniqueConstraints = @UniqueConstraint(name = "uk_weekly_game_member",
        columnNames = {"week_start", "game", "member_id"}),
        indexes = @Index(name = "idx_weekly_game_ranking", columnList = "week_start,game,score,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WeeklyGameScore {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MiniGame game;

    @Column(nullable = false)
    private int score;

    public WeeklyGameScore(Member member, LocalDate weekStart, MiniGame game, int score) {
        this.member = member;
        this.weekStart = weekStart;
        this.game = game;
        this.score = score;
    }

    public void improve(int candidate) {
        if (game.isBetter(candidate, score)) score = candidate;
    }
}

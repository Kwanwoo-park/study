package spring.study.game.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "game_score",
        uniqueConstraints = @UniqueConstraint(name = "uk_game_score_member_game", columnNames = {"member_id", "game"}),
        indexes = @Index(name = "idx_game_score_ranking", columnList = "game,score,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GameScore {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MiniGame game;

    @Column(nullable = false)
    private int score;

    public GameScore(Member member, MiniGame game, int score) {
        this.member = member;
        this.game = game;
        this.score = score;
    }

    public void improve(int candidate) {
        if (game.isBetter(candidate, score)) score = candidate;
    }
}

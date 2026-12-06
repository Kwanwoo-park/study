package spring.study.game.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.game.entity.GameScore;
import spring.study.game.entity.MiniGame;

import java.util.List;
import java.util.Optional;

public interface GameScoreRepository extends JpaRepository<GameScore, Long> {
    Optional<GameScore> findByMemberIdAndGame(Long memberId, MiniGame game);

    @EntityGraph(attributePaths = "member")
    List<GameScore> findByGame(MiniGame game, Pageable pageable);

    long countByGameAndScoreGreaterThan(MiniGame game, int score);

    long countByGameAndScoreLessThan(MiniGame game, int score);
}

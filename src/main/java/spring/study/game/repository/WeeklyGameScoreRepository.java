package spring.study.game.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.game.entity.MiniGame;
import spring.study.game.entity.WeeklyGameScore;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WeeklyGameScoreRepository extends JpaRepository<WeeklyGameScore, Long> {
    Optional<WeeklyGameScore> findByWeekStartAndGameAndMemberId(LocalDate week, MiniGame game, Long memberId);

    @EntityGraph(attributePaths = "member")
    List<WeeklyGameScore> findByWeekStartAndGame(LocalDate week, MiniGame game, Pageable pageable);

    long countByWeekStartAndGameAndScoreLessThan(LocalDate week, MiniGame game, int score);

    long countByWeekStartAndGameAndScoreGreaterThan(LocalDate week, MiniGame game, int score);
}

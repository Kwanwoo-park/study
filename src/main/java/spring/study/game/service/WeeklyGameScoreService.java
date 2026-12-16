package spring.study.game.service;

import spring.study.common.time.ServiceTime;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.entity.MiniGame;
import spring.study.game.entity.WeeklyGameScore;
import spring.study.game.repository.WeeklyGameScoreRepository;
import spring.study.member.entity.Member;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class WeeklyGameScoreService {
    private final WeeklyGameScoreRepository scores;

    public LocalDate weekStart() {
        return ServiceTime.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(LocalDate week, MiniGame game, Member member, int score) {
        scores.findByWeekStartAndGameAndMemberId(week, game, member.getId()).ifPresentOrElse(
                row -> row.improve(score), () -> scores.save(new WeeklyGameScore(member, week, game, score)));
    }

    @Transactional(readOnly = true)
    public GameLeaderboard.Weekly standings(LocalDate week, MiniGame game, Long memberId) {
        Sort.Direction direction = game.lowerIsBetter() ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort order = Sort.by(direction, "score").and(Sort.by("id"));
        List<GameLeaderboard.Entry> leaders = new ArrayList<>();
        for (var row : scores.findByWeekStartAndGame(week, game, PageRequest.of(0, 10, order))) {
            int i = leaders.size();
            long rank = i > 0 && leaders.get(i - 1).score() == row.getScore() ? leaders.get(i - 1).rank() : i + 1L;
            leaders.add(new GameLeaderboard.Entry(rank, GameLeaderboard.visibleName(row.getMember()), row.getScore()));
        }
        var previous = rank(week.minusWeeks(1), game, memberId);
        return new GameLeaderboard.Weekly(week, leaders, rank(week, game, memberId), previous == null ? null : previous.rank());
    }

    private GameLeaderboard.PersonalRecord rank(LocalDate week, MiniGame game, Long memberId) {
        if (memberId == null) return null;
        return scores.findByWeekStartAndGameAndMemberId(week, game, memberId).map(record -> {
            int score = record.getScore();
            long better = game.lowerIsBetter() ? scores.countByWeekStartAndGameAndScoreLessThan(week, game, score)
                    : scores.countByWeekStartAndGameAndScoreGreaterThan(week, game, score);
            return new GameLeaderboard.PersonalRecord(better + 1, score);
        }).orElse(null);
    }
}

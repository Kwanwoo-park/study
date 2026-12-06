package spring.study.game.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.entity.CommonVisibility;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.entity.GameScore;
import spring.study.game.entity.MiniGame;
import spring.study.game.repository.GameScoreRepository;
import spring.study.member.entity.Member;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GameScoreService {
    private static final int LEADERBOARD_SIZE = 10;

    private final GameScoreRepository scores;

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveBest(MiniGame game, Member member, int score) {
        scores.findByMemberIdAndGame(member.getId(), game).ifPresentOrElse(
                record -> record.improve(score),
                () -> scores.save(new GameScore(member, game, score)));
    }

    @Transactional(readOnly = true)
    public GameLeaderboard leaderboard(MiniGame game, Long memberId) {
        Sort.Direction direction = game.lowerIsBetter() ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort order = Sort.by(direction, "score").and(Sort.by("id"));
        List<GameScore> top = scores.findByGame(game, PageRequest.of(0, LEADERBOARD_SIZE, order));
        List<GameLeaderboard.Entry> leaders = new ArrayList<>(top.size());

        for (int i = 0; i < top.size(); i++) {
            GameScore row = top.get(i);
            long rank = i > 0 && top.get(i - 1).getScore() == row.getScore() ? leaders.get(i - 1).rank() : i + 1L;
            leaders.add(new GameLeaderboard.Entry(rank, publicName(row.getMember()), row.getScore()));
        }

        GameLeaderboard.PersonalRecord personal = memberId == null ? null : scores.findByMemberIdAndGame(memberId, game)
                .map(record -> personalRank(game, record.getScore()))
                .orElse(null);
        return new GameLeaderboard(leaders, personal);
    }

    private GameLeaderboard.PersonalRecord personalRank(MiniGame game, int score) {
        long better = game.lowerIsBetter() ? scores.countByGameAndScoreLessThan(game, score)
                : scores.countByGameAndScoreGreaterThan(game, score);
        return new GameLeaderboard.PersonalRecord(better + 1, score);
    }

    private String publicName(Member member) {
        if (member.getVisibility() != CommonVisibility.PUBLIC || member.isAccessBlocked()) return "비공개 회원";
        String name = member.getName();
        return name == null || name.isBlank() ? "이름 없는 회원" : name;
    }
}

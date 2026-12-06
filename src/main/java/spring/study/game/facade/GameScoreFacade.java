package spring.study.game.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.entity.MiniGame;
import spring.study.game.service.GameScoreService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class GameScoreFacade {
    private final GameScoreService scores;
    private final MemberService members;

    public GameLeaderboard leaderboard(String game, Member member) {
        return scores.leaderboard(parseGame(game), member == null ? null : member.getId());
    }

    @Transactional
    public GameLeaderboard saveBest(String game, Member member, Integer score) {
        if (member == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        MiniGame miniGame = parseGame(game);
        if (!miniGame.accepts(score))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "유효한 게임 기록을 입력해 주세요.");

        // Lock the member even when their first score row does not exist yet.
        Member locked = members.findByIdForUpdate(member.getId())
                .filter(account -> !account.isAccessBlocked())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        scores.saveBest(miniGame, locked, score);
        return scores.leaderboard(miniGame, locked.getId());
    }

    private MiniGame parseGame(String game) {
        try {
            return MiniGame.valueOf(game.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게임을 찾을 수 없습니다.");
        }
    }
}

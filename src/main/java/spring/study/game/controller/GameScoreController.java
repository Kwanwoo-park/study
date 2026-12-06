package spring.study.game.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.facade.GameScoreFacade;
import spring.study.member.entity.Member;

@RestController
@RequestMapping("/api/games")
@RequiredArgsConstructor
public class GameScoreController {
    private final GameScoreFacade scores;

    @GetMapping("/csrf")
    public ResponseEntity<GameCsrf> csrf(CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new GameCsrf(token.getHeaderName(), token.getToken()));
    }

    @GetMapping("/{game}/leaderboard")
    public ResponseEntity<GameLeaderboard> leaderboard(@PathVariable String game, @AuthenticationPrincipal Member member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scores.leaderboard(game, member));
    }

    @PutMapping("/{game}/record")
    public ResponseEntity<GameLeaderboard> save(@PathVariable String game, @RequestBody ScoreRequest record,
                                                 @AuthenticationPrincipal Member member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scores.saveBest(game, member, record.score()));
    }

    public record ScoreRequest(Integer score) {}

    public record GameCsrf(String headerName, String token) {}
}

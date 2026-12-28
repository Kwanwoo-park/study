package spring.study.favorite.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.favorite.facade.FavoriteApiFacade;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/favorite")
public class FavoriteApiController {
    private final JwtManager jwtManager;
    private final FavoriteApiFacade favoriteApiFacade;

    @GetMapping("/list")
    public ResponseEntity<?> getFavoriteList(
            @RequestParam Long id,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return favoriteApiFacade.getList(id, member, cursor, limit);
    }

    @PostMapping("/like")
    public ResponseEntity<?> favoriteAction(@RequestParam Long id) {
        Member member = jwtManager.requireMember();
        return favoriteApiFacade.like(id, member);
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> favoriteDelete(@RequestParam Long id) {
        Member member = jwtManager.requireMember();
        return favoriteApiFacade.unlike(id, member);
    }
}

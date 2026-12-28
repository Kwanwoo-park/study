package spring.study.favorite.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.dto.PageView;
import spring.study.common.dto.Reactions;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.component.BoardReactions;
import spring.study.favorite.dto.FavoriteResponseDto;
import spring.study.favorite.entity.Favorite;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static spring.study.common.web.BoardInteractionResponses.forbiddenBoard;

@Service
@RequiredArgsConstructor
public class FavoriteApiFacade {
    private final BoardReactions reactions;
    private final FavoriteService favoriteService;
    private final FollowService followService;
    private final BoardService boardService;
    private final VisibilityAccessPolicy visibilityPolicy;

    public ResponseEntity<?> getList(Long id, Member member, int cursor, int limit) {
        Board board = boardService.findById(id);

        if (!visibilityPolicy.canViewBoard(board, member))
            return forbiddenBoard();

        long totalCount = favoriteService.countFavorites(board);
        List<Favorite> favorites = favoriteService.getFavorites(board, cursor, limit);
        var profileIds = new HashMap<Long, Long>();
        for (Favorite favorite : favorites) {
            profileIds.put(favorite.getId(), favorite.getMember().getId());
        }

        return ResponseEntity.ok(Map.of(
                "list", favorites.stream().map(FavoriteResponseDto::new).toList(),
                "email", member.getEmail(),
                "following", followService.followingByRow(member, profileIds),
                "totalCount", totalCount,
                "nextCursor", PageView.nextCursor(cursor, limit, totalCount),
                "result", 10L
        ));
    }

    @Transactional
    public ResponseEntity<?> like(Long id, Member member) {
        return setLiked(id, member, true);
    }

    @Transactional
    public ResponseEntity<?> unlike(Long id, Member member) {
        return setLiked(id, member, false);
    }

    private ResponseEntity<?> setLiked(Long id, Member member, boolean liked) {
        var change = reactions.set(member, id, liked ? Reactions.LIKE : "");
        return ResponseEntity.ok(Map.of("result", change.id(), "liked", change.reactions().mine() != null,
                "count", change.reactions().total()));
    }
}

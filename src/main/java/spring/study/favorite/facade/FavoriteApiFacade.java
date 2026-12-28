package spring.study.favorite.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.dto.PageView;
import spring.study.common.dto.Reactions;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.favorite.component.BoardReactions;
import spring.study.favorite.dto.FavoriteResponseDto;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;

import java.util.HashMap;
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

    @Transactional(readOnly = true)
    public ResponseEntity<?> getList(Long id, Member member, int cursor, int limit) {
        Board board = boardService.findForDiscussion(id);

        if (!visibilityPolicy.canViewBoard(board, member))
            return forbiddenBoard();

        Page<FavoriteResponseDto> favorites = favoriteService.getFavorites(board, cursor, limit);
        Map<Long, Long> profileIds = new HashMap<>();
        favorites.forEach(row -> profileIds.put(row.getId(), row.getMember().id()));

        return ApiResponses.ok(Map.of(
                "list", favorites.getContent(),
                "email", member.getEmail(),
                "following", followService.followingByRow(member, profileIds),
                "totalCount", favorites.getTotalElements(),
                "nextCursor", PageView.nextCursor(cursor, favorites.hasNext()),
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
        BoardReactions.Change change = reactions.set(member, id, liked ? Reactions.LIKE : "");
        return ApiResponses.ok(Map.of("result", change.id(), "liked", change.reactions().mine() != null,
                "count", change.reactions().total()));
    }
}

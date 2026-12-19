package spring.study.favorite.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.dto.PageView;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.dto.FavoriteResponseDto;
import spring.study.favorite.entity.Favorite;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class FavoriteFacade {
    private final MemberService members;
    private final FavoriteService favoriteService;
    private final FollowService followService;
    private final BoardService boardService;
    private final NotificationService notificationService;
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
        // Serialize this member's mutations before reading the relation, including when no row exists yet.
        Member actor = members.findByIdForUpdate(member.getId()).orElseThrow();
        Board board = boardService.findById(id);
        if (!visibilityPolicy.canViewBoard(board, actor)) return forbiddenBoard();

        Favorite favorite = favoriteService.findByMemberAndBoard(actor, board);
        if (liked && favorite == null) {
            favorite = favoriteService.save(actor, board);
            Member author = board.getMember();
            if (!actor.getId().equals(author.getId())) {
                notificationService.createNotification(author, actor.getName() + "님이 게시글에 좋아요를 눌렀습니다", Group.FAVORITE, id.toString()).addMember(author);
            }
        } else if (!liked && favorite != null) {
            favoriteService.deleteById(favorite);
        }
        return ResponseEntity.ok(Map.of("result", favorite == null ? 1L : favorite.getId(),
                "liked", liked, "count", favoriteService.countFavorites(board)));
    }

    private ResponseEntity<?> forbiddenBoard() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "result", -403L,
                "message", "접근할 수 없는 게시글입니다"
        ));
    }
}

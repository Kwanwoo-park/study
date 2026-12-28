package spring.study.favorite.component;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.dto.Reactions;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.entity.Favorite;
import spring.study.favorite.service.FavoriteService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

/** The legacy heart and the emoji picker update the same member/post pair. */
@Component
@RequiredArgsConstructor
public class BoardReactions {
    private final MemberService members;
    private final BoardService boards;
    private final FavoriteService favorites;
    private final VisibilityAccessPolicy visibility;
    private final NotificationService notifications;

    public record Change(long id, Reactions reactions) {}

    @Transactional(readOnly = true)
    public Reactions read(Member viewer, long id) {
        visibleBoard(viewer, id);
        return favorites.reactions(viewer, id);
    }

    @Transactional
    public Change set(Member viewer, long id, String emoji) {
        Reactions.validate(emoji);
        // Lock before the first lookup, including when the member hasn't reacted yet.
        Member actor = members.findByIdForUpdate(viewer.getId()).orElseThrow();
        Board board = visibleBoard(actor, id);
        Favorite current = favorites.findByMemberAndBoard(actor, board);
        if (emoji.isEmpty()) {
            if (current != null) favorites.deleteById(current);
        } else if (current != null) {
            current.setEmoji(emoji);
        } else {
            current = favorites.save(actor, board, emoji);
            Member author = board.getMember();
            if (!actor.getId().equals(author.getId())) {
                String message = actor.getName() + "님이 게시글에 " + (Reactions.LIKE.equals(emoji)
                        ? "좋아요를 눌렀습니다" : emoji + " 반응을 남겼습니다");
                notifications.createNotification(author, message, Group.FAVORITE, Long.toString(id)).addMember(author);
            }
        }
        return new Change(current == null ? 1L : current.getId(), favorites.reactions(actor, id));
    }

    private Board visibleBoard(Member viewer, long id) {
        Board board = boards.findById(id);
        if (!visibility.canViewBoard(board, viewer)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "접근할 수 없는 게시글입니다.");
        }
        return board;
    }
}

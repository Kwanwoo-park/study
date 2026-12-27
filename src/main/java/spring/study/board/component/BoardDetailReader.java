package spring.study.board.component;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.comment.service.CommentService;
import spring.study.common.dto.Reactions;
import spring.study.common.service.VisibilityAccessPolicy.BoardScope;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.service.FavoriteService;
import spring.study.member.entity.Member;

import java.util.Optional;

/** The HTML page and the profile gallery must use the same visibility filter for adjacent posts. */
@Component
@RequiredArgsConstructor
public class BoardDetailReader {
    private final BoardService boards;
    private final VisibilityAccessPolicy visibility;
    private final FavoriteService favorites;
    private final CommentService comments;
    private final BoardBookmarkService bookmarks;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher events;

    public record Detail(BoardResponseDto board, BoardService.Neighbors neighbors, Reactions reactions,
                         long commentCount, boolean bookmarked) {
        public boolean liked() { return reactions.mine() != null; }
        public long favoriteCount() { return reactions.total(); }
        public String reaction() { return liked() ? reactions.mine() : ""; }
    }

    public Optional<Detail> find(Long id, Member viewer) {
        return boards.findOptional(id).map(board -> {
            BoardScope scope = visibility.boardScope(board.getMember(), viewer, board.getVisibility());
            if (scope == BoardScope.DENIED) {
                throw new AccessDeniedException("비공개 게시물입니다.");
            }
            boolean locked = visibility.isLocked(board, viewer);
            if (!locked && events != null && viewer != null && viewer.getId() != null)
                events.publishEvent(new spring.study.activity.ViewRecorder.View(viewer.getId(), id,
                        !board.isPaid() && board.getVisibility() == spring.study.common.entity.CommonVisibility.PUBLIC));
            return new Detail(new BoardResponseDto(board, locked),
                    boards.neighbors(id, board.getMember(), scope == BoardScope.INCLUDING_PRIVATE),
                    locked ? Reactions.EMPTY : favorites.reactions(viewer, id),
                    locked ? 0 : comments.countComments(board), bookmarks.contains(viewer, id));
        });
    }
}

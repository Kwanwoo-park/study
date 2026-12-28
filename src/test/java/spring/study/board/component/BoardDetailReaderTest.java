package spring.study.board.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.comment.service.CommentService;
import spring.study.common.dto.Reactions;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.repository.FollowRepository;
import spring.study.member.entity.Member;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BoardDetailReaderTest {
    private final BoardService boards = mock(BoardService.class);
    private final FollowRepository follows = mock(FollowRepository.class);
    private final FavoriteService favorites = mock(FavoriteService.class);
    private final CommentService comments = mock(CommentService.class);
    private final BoardBookmarkService bookmarks = mock(BoardBookmarkService.class);
    private final BoardDetailReader reader = new BoardDetailReader(boards,
            new VisibilityAccessPolicy(follows, mock(BoardPurchases.class)), favorites, comments, bookmarks);
    private final Member author = Member.builder().id(1L).build();
    private final Member viewer = Member.builder().id(2L).build();

    @Test
    void missingPostDoesNotLoadRelationshipsOrCounts() {
        when(boards.findOptional(10L)).thenReturn(Optional.empty());

        assertThat(reader.find(10L, viewer)).isEmpty();
        verifyNoInteractions(follows, favorites, comments, bookmarks);
    }

    @Test
    void privatePostDoesNotExposeNeighborsOrStatsToNonFollowers() {
        post(CommonVisibility.PRIVATE);

        assertThatThrownBy(() -> reader.find(10L, viewer)).isInstanceOf(AccessDeniedException.class);
        verify(boards, never()).neighbors(anyLong(), any(), anyBoolean());
        verifyNoInteractions(favorites, comments, bookmarks);
    }

    @Test
    void publicPostDoesNotExposePrivateNeighborsToNonFollowers() {
        Board post = post(CommonVisibility.PUBLIC);
        when(boards.neighbors(10L, author, false)).thenReturn(new BoardService.Neighbors(12L, 8L));
        Reactions reactions = new Reactions(java.util.Map.of("👍", 2L), "👍");
        when(favorites.reactions(viewer, 10L)).thenReturn(reactions);
        when(comments.countComments(post)).thenReturn(3L);
        when(bookmarks.contains(viewer, 10L)).thenReturn(true);

        BoardDetailReader.Detail detail = reader.find(10L, viewer).orElseThrow();

        assertThat(detail.board().getId()).isEqualTo(post.getId());
        assertThat(detail.board().isLocked()).isFalse();
        assertThat(detail).isEqualTo(new BoardDetailReader.Detail(detail.board(),
                new BoardService.Neighbors(12L, 8L), reactions, 3L, true));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void authorAndFollowersCanNavigatePrivatePosts(boolean isAuthor) {
        post(CommonVisibility.PRIVATE);
        when(follows.existsByFollowerAndFollowing(viewer, author)).thenReturn(true);
        BoardService.Neighbors neighbors = new BoardService.Neighbors(11L, 9L);
        when(boards.neighbors(10L, author, true)).thenReturn(neighbors);

        BoardDetailReader.Detail detail = reader.find(10L, isAuthor ? author : viewer).orElseThrow();
        assertThat(detail.neighbors()).isEqualTo(neighbors);
    }

    private Board post(CommonVisibility visibility) {
        Board board = Board.builder().id(10L).member(author).visibility(visibility).build();
        when(boards.findOptional(10L)).thenReturn(Optional.of(board));
        return board;
    }
}

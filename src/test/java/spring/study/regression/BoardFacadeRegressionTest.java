package spring.study.regression;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import spring.study.board.component.BoardCleanup;
import spring.study.board.entity.Board;
import spring.study.board.facade.BoardApiFacade;
import spring.study.board.service.BoardService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BoardFacadeRegressionTest {
    @Mock private BoardService boards;
    @Mock private BoardCleanup cleanup;
    @InjectMocks private BoardApiFacade facade;

    private final Member owner = member(1L, Role.USER);
    private final Board board = Board.builder().id(100L).member(owner).build();

    @BeforeEach
    void findExistingBoard() {
        when(boards.findById(board.getId())).thenReturn(board);
    }

    @Test
    void nonOwnerGetsForbiddenOnDelete() {
        var response = facade.deleteBoard(board.getId(), member(2L, Role.USER));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(board.getPublication()).isEqualTo("LIVE");
        verifyNoInteractions(cleanup);
        verify(boards, never()).deletePermanently(any());
    }

    @Test
    void ownerDeletionKeepsDependenciesWhilePostIsInTrash() {
        var response = facade.deleteBoard(board.getId(), owner);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(board.getPublication()).isEqualTo("TRASH");
        assertThat(board.getReleaseAt()).isNotNull();
        verifyNoInteractions(cleanup);
        verify(boards, never()).deletePermanently(any());
    }

    @Test
    void adminDeletingAnotherMembersPostRemovesDependenciesBeforePermanentDeletion() {
        var response = facade.deleteBoard(board.getId(), member(3L, Role.ADMIN));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var order = inOrder(cleanup, boards);
        order.verify(cleanup).removeDependencies(board);
        order.verify(boards).deletePermanently(board);
    }

    private Member member(Long id, Role role) {
        return Member.builder().id(id).role(role).email(id + "@example.test").build();
    }
}

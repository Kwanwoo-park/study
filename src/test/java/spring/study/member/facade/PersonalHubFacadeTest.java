package spring.study.member.facade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.SliceImpl;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.service.BoardService;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.member.dto.HubSection;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoPageDto;
import spring.study.memo.dto.MemoSummaryDto;
import spring.study.memo.service.MemoService;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.service.TodoService;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PersonalHubFacadeTest {
    @Mock BoardService boards;
    @Mock TodoService todos;
    @Mock MemoService memos;
    @Mock ChatRoomMemberService rooms;
    @InjectMocks PersonalHubApiFacade hub;

    private final Member viewer = Member.builder().id(7L).build();
    private final MemoSummaryDto memo = new MemoSummaryDto(4L, "회의", "요약", null, false, 1L, null, null);

    @Test
    void blankQueryReturnsDueTasksRepliesAndRecentMemosInOrder() {
        LocalDate today = LocalDate.of(2026, 12, 18);
        TodoResponseDto due = new TodoResponseDto(1L, "발표", false, null, null, today);
        TodoResponseDto overdue = new TodoResponseDto(2L, "검토", false, null, null, today.minusDays(1));
        when(todos.findByDueDate(viewer, TodoDueFilter.TODAY, 0, 5)).thenReturn(new PageImpl<>(List.of(due)));
        when(todos.findByDueDate(viewer, TodoDueFilter.OVERDUE, 0, 5)).thenReturn(new PageImpl<>(List.of(overdue)));
        ChatRoom room = ChatRoom.builder().roomId("room").name("공통 이름").build();
        when(rooms.unreadReplies(viewer)).thenReturn(List.of(new ChatRoomRow(room, List.of(), 3, "message", "내 모임")));
        when(memos.recent(viewer)).thenReturn(List.of(memo));

        assertThat(hub.load(viewer, "  ")).containsExactly(
                new HubSection("오늘 할 일", List.of(new Item("TODAY", 1L, "발표", "2026-12-18"))),
                new HubSection("기한이 지난 할 일", List.of(new Item("OVERDUE", 2L, "검토", "2026-12-17"))),
                new HubSection("내 메시지에 온 답장", List.of(new Item("CHAT", "room", "내 모임", "3건", "message"))),
                new HubSection("최근 편집한 메모", List.of(new Item("MEMO", 4L, "회의", "요약"))));
        verifyNoInteractions(boards);
    }

    @Test
    void searchTrimsTheQueryAndOmitsEmptySections() {
        SliceImpl<BoardSearchHit> hits = new SliceImpl<>(List.of(new BoardSearchHit(5L, "작성자", "회의 공지")));
        when(boards.searchCards(viewer, "회의", true, null, 0))
                .thenReturn(List.of(new BoardSearchCard(BoardSearchGroup.CONTENT, hits)));
        when(todos.searchOwn(viewer, "회의")).thenReturn(List.of(
                new TodoResponseDto(1L, "회의 준비", false, null, null, null),
                new TodoResponseDto(2L, "회의 예약", true, null, null, null)));
        when(memos.list(viewer, "회의", false, null, 0)).thenReturn(new MemoPageDto(List.of(), 0, 0, 0, 0, 0));

        assertThat(hub.load(viewer, " 회의 ")).containsExactly(
                new HubSection("저장한 글", List.of(new Item("BOARD", 5L, "작성자", "회의 공지"))),
                new HubSection("할 일", List.of(new Item("TODO", 1L, "회의 준비", "진행 중"),
                        new Item("TODO", 2L, "회의 예약", "완료"))));
        verifyNoInteractions(rooms);
    }

    @Test
    void rejectsLongQueriesBeforeLoadingAnySection() {
        assertThatIllegalArgumentException().isThrownBy(() -> hub.load(viewer, "가".repeat(121)));
        verifyNoInteractions(boards, todos, memos, rooms);
    }
}

package spring.study.member.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.service.BoardService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.member.dto.HubSection;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.entity.Member;
import spring.study.memo.service.MemoService;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.service.TodoService;

import java.util.ArrayList;
import java.util.List;

import static spring.study.member.dto.HubSection.add;

@Service
@RequiredArgsConstructor
public class PersonalHubFacade {
    private final BoardService boards;
    private final TodoService todos;
    private final MemoService memos;
    private final ChatRoomMemberService rooms;

    @Transactional(readOnly = true)
    public List<HubSection> load(Member viewer, String input) {
        String query = input.strip();
        if (query.length() > 120) throw new IllegalArgumentException("검색어는 120자까지 입력해 주세요");
        var sections = new ArrayList<HubSection>();
        if (query.isEmpty()) {
            add(sections, "오늘 마감", todoItems(todos.findByDueDate(viewer, TodoDueFilter.TODAY, 0, 5).getContent(), "TODAY"));
            add(sections, "기한이 지난 할 일", todoItems(todos.findByDueDate(viewer, TodoDueFilter.OVERDUE, 0, 5).getContent(), "OVERDUE"));
            add(sections, "내 메시지에 온 답장", rooms.unreadReplies(viewer).stream()
                    .map(r -> new Item("CHAT", r.room().getRoomId(), r.previewName().isBlank() ? "채팅방" : r.previewName(), r.unreadCount() + "건", rooms.firstReply(viewer, r.room()))).toList());
        } else {
            var saved = boards.searchCards(viewer, query, true, null, 0);
            add(sections, "저장한 글", HubSection.boardItems(saved));
            add(sections, "할 일", todoItems(todos.searchOwn(viewer, query), "TODO"));
        }
        var notes = query.isEmpty() ? memos.recent(viewer) : memos.list(viewer, query, false, null, 0).content();
        add(sections, query.isEmpty() ? "최근 편집한 메모" : "내 메모", notes.stream()
                .map(m -> new Item("MEMO", m.id(), m.title(), m.preview())).toList());
        return sections;
    }

    private List<Item> todoItems(List<TodoResponseDto> items, String type) {
        return items.stream().map(t -> new Item(type, t.id(), t.content(),
                t.completed() ? "완료" : t.dueDate() == null ? "진행 중" : t.dueDate().toString())).toList();
    }

}

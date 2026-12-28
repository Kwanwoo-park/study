package spring.study.member.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.service.BoardService;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.member.dto.HubSection;
import spring.study.member.dto.SearchScope;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoSummaryDto;
import spring.study.memo.service.MemoService;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.service.TodoService;

import java.util.ArrayList;
import java.util.List;

import static spring.study.member.dto.HubSection.add;

@Service
@RequiredArgsConstructor
public class PersonalHubApiFacade {
    private final BoardService boards;
    private final TodoService todos;
    private final MemoService memos;
    private final ChatRoomMemberService rooms;

    @Transactional(readOnly = true)
    public List<HubSection> load(Member viewer, String input) {
        return load(viewer,input,SearchScope.ALL);
    }

    @Transactional(readOnly=true)
    public List<HubSection> load(Member viewer,String input,SearchScope scope) {
        String query = input.strip();
        if (query.length() > 120) throw new IllegalArgumentException("검색어는 120자까지 입력해 주세요");
        return query.isEmpty() ? today(viewer) : search(viewer, query,scope);
    }

    private List<HubSection> today(Member viewer) {
        ArrayList<HubSection> sections = new ArrayList<>();
        add(sections, "오늘 할 일", dueItems(viewer, TodoDueFilter.TODAY));
        add(sections, "기한이 지난 할 일", dueItems(viewer, TodoDueFilter.OVERDUE));
        add(sections, "내 메시지에 온 답장", rooms.unreadReplies(viewer).stream()
                .map(PersonalHubApiFacade::replyItem).toList());
        add(sections, "최근 편집한 메모", memoItems(memos.recent(viewer)));
        return sections;
    }

    private List<HubSection> search(Member viewer, String query, SearchScope scope) {
        ArrayList<HubSection> sections = new ArrayList<>();
        scope.collect(SearchScope.SAVED,()->add(sections,"저장한 글",
                HubSection.boardItems(boards.searchCards(viewer,query,true,null,0))));
        scope.collect(SearchScope.TODO,()->add(sections,"할 일",todoItems(todos.searchOwn(viewer,query),"TODO")));
        scope.collect(SearchScope.MEMO,()->add(sections,"내 메모",memoItems(memos.list(viewer,query,false,null,0).content())));
        return sections;
    }

    private static Item replyItem(ChatRoomRow row) {
        String name = row.previewName();
        return new Item("CHAT", row.room().getRoomId(), name.isBlank() ? "채팅방" : name,
                row.unreadCount() + "건", row.firstReplyId());
    }

    private List<Item> dueItems(Member viewer, TodoDueFilter due) {
        return todoItems(todos.findByDueDate(viewer, due, 0, 5).getContent(), due.name());
    }

    private static List<Item> todoItems(List<TodoResponseDto> tasks, String type) {
        return tasks.stream().map(task -> new Item(type, task.id(), task.content(), todoDetail(task))).toList();
    }

    private static String todoDetail(TodoResponseDto task) {
        if (task.completed()) return "완료";
        if (task.startDate() != null) return task.startDate() + " ~ " + task.dueDate();
        return task.dueDate() == null ? "진행 중" : task.dueDate().toString();
    }

    private static List<Item> memoItems(List<MemoSummaryDto> notes) {
        return notes.stream().map(note -> new Item("MEMO", note.id(), note.title(), note.preview())).toList();
    }
}

package spring.study.todo.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import spring.study.board.service.BoardService;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.todo.dto.TodoRequestDto;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.entity.TodoSeries;
import spring.study.todo.service.TodoSeriesService;
import spring.study.todo.service.TodoService;

import java.time.LocalDate;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TodoApiFacade {
    private final TodoService todoService;
    private final TodoSeriesService seriesService;
    private final BoardService boards;
    private final ChatRoomService rooms;
    private final ChatRoomMemberService participants;
    private final ChatMessageService messages;
    private final VisibilityAccessPolicy visibility;

    public ResponseEntity<?> list(Member member, Boolean completed, TodoDueFilter due, int page, int size) {
        Page<TodoResponseDto> todos = due == null || Boolean.TRUE.equals(completed)
                ? todoService.findByMember(member, completed, page, size)
                : todoService.findByDueDate(member, due, page, size);

        return ApiResponses.page(todos, Map.of("hasNext", todos.hasNext()));
    }

    public ResponseEntity<?> detail(Long id, Member member) {
        return todoResponse(todoService.findById(id, member));
    }

    @Transactional
    public ResponseEntity<?> create(TodoRequestDto request, Member member) {
        String source = sourceLink(request, member);
        if (request.frequency() != null) {
            if (request.startDate() != null) throw new IllegalArgumentException("반복 할 일에는 기간을 지정할 수 없습니다");
            TodoSeries series = seriesService.start(member, request.content(), source, request.frequency(), request.dueDate());
            return todoResponse(todoService.createOccurrence(series, request.dueDate()));
        }
        return todoResponse(todoService.create(request.content(), request.startDate(), request.dueDate(), member, source));
    }

    private String sourceLink(TodoRequestDto request, Member member) {
        boolean hasChat = request.roomId() != null || request.messageId() != null;
        if (request.boardId() == null) {
            return hasChat ? chatLink(request.roomId(), request.messageId(), member) : null;
        }
        if (hasChat) throw new IllegalArgumentException("원문은 하나만 선택해 주세요");
        if (!visibility.canViewBoard(boards.findById(request.boardId()), member))
            throw new ResourceNotFoundException("게시글 원문을 열 수 없습니다");

        return "/board/view?id=" + request.boardId();
    }

    private String chatLink(String roomId, String messageId, Member member) {
        if (roomId == null || messageId == null)
            throw new IllegalArgumentException("채팅방과 메시지를 확인해 주세요");

        ChatRoom room = rooms.find(roomId);
        if (room == null || !participants.exist(member, room)
                || messages.findReference(room, member, messageId).isEmpty()) {
            throw new ResourceNotFoundException("메시지 원문을 열 수 없습니다");
        }

        String source = UriComponentsBuilder.fromPath("/chat/chatRoom")
                .queryParam("roomId", "{room}")
                .queryParam("messageId", "{id}")
                .encode()
                .buildAndExpand(roomId, messageId)
                .toUriString();
        if (source.length() > 500) throw new IllegalArgumentException("원문 주소가 너무 깁니다");
        return source;
    }

    public ResponseEntity<?> stopSeries(long id, Member member) {
        seriesService.stop(id, member);
        return ApiResponses.ok(Map.of("result", id));
    }

    public ResponseEntity<?> updateDates(Long id, LocalDate startDate, LocalDate dueDate, Member member) {
        return todoResponse(todoService.updateDates(id, startDate, dueDate, member));
    }

    public ResponseEntity<?> update(Long id, String content, Member member) {
        return todoResponse(todoService.update(id, content, member));
    }

    public ResponseEntity<?> updateCompletion(Long id, Boolean completed, Member member) {
        return todoResponse(todoService.updateCompletion(id, completed, member));
    }

    public ResponseEntity<?> delete(Long id, Member member) {
        todoService.delete(id, member);

        return ApiResponses.ok(Map.of("result", id));
    }

    private ResponseEntity<?> todoResponse(TodoResponseDto todo) {
        return ApiResponses.ok(Map.of("result", todo.id(), "todo", todo));
    }
}

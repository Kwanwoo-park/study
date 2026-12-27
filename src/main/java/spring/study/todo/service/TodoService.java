package spring.study.todo.service;

import org.springframework.context.ApplicationEventPublisher;
import spring.study.activity.Activity;
import spring.study.activity.Activity.Kind;

import spring.study.common.time.ServiceTime;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.member.entity.Member;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.Todo;
import spring.study.todo.entity.TodoSeries;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.repository.TodoRepository;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TodoService {
    private static final int MAX_PAGE_SIZE = 100;
    private final TodoRepository todoRepository;
    private final ApplicationEventPublisher activityEvents;

    public Page<TodoResponseDto> findByMember(Member member, Boolean completed, int page, int size) {
        requireMember(member);
        Sort sort = Sort.by(Sort.Direction.DESC, "registerTime", "id");
        if (Boolean.TRUE.equals(completed)) sort = Sort.by(Sort.Direction.DESC, "completedAt", "id");

        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), sort);
        Page<Todo> todos;
        if (completed == null) todos = todoRepository.findByMember(member, pageable);
        else todos = todoRepository.findByMemberAndCompleted(member, completed, pageable);

        return todos.map(TodoResponseDto::new);
    }

    public java.util.List<TodoResponseDto> searchOwn(Member viewer, String query) {
        requireMember(viewer);
        return todoRepository.searchOwn(viewer, spring.study.common.search.KeyboardSearch.containsPatterns(query),
                PageRequest.of(0, 20)).stream().map(TodoResponseDto::new).toList();
    }

    public TodoResponseDto findById(Long id, Member member) {
        return new TodoResponseDto(findOwnedTodo(id, member));
    }

    public Page<TodoResponseDto> findByDueDate(Member member, TodoDueFilter due, int page, int size) {
        requireMember(member);
        LocalDate today = ServiceTime.today();
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by("dueDate", "id"));
        Page<Todo> todos = switch (due) {
            case OVERDUE -> todoRepository.findByMemberAndCompletedFalseAndDueDateBefore(member, today, pageable);
            case TODAY -> todoRepository.findActiveOn(member, today, pageable);
            case UPCOMING -> todoRepository.findUpcoming(member, today, pageable);
        };
        return todos.map(TodoResponseDto::new);
    }

    public Page<TodoResponseDto> findCompletedForWeek(Member member, LocalDate start, LocalDate end) {
        requireMember(member);
        return todoRepository.findByMemberAndCompletedTrueAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(
                member, start.atStartOfDay(), end.atStartOfDay(), PageRequest.of(0, MAX_PAGE_SIZE,
                        Sort.by(Sort.Direction.DESC, "completedAt", "id"))).map(TodoResponseDto::new);
    }

    @Transactional
    public TodoResponseDto create(String content, Member member) {
        return create(content, null, member);
    }

    @Transactional
    public TodoResponseDto create(String content, LocalDate dueDate, Member member) {
        return create(content, dueDate, member, null);
    }

    @Transactional
    public TodoResponseDto create(String content, LocalDate dueDate, Member member, String sourceUrl) {
        return create(content, null, dueDate, member, sourceUrl);
    }

    @Transactional
    public TodoResponseDto create(String content, LocalDate startDate, LocalDate dueDate, Member member, String sourceUrl) {
        requireMember(member);
        Todo todo = Todo.builder().member(member).content(Todo.validateContent(content)).completed(false).build();
        todo.changeDates(startDate, dueDate);
        todo.attachSource(sourceUrl);

        return new TodoResponseDto(todoRepository.save(todo));
    }

    @Transactional
    public TodoResponseDto createOccurrence(TodoSeries series, LocalDate date) {
        Todo occurrence = Todo.builder().member(series.getMember()).content(series.getContent()).build();
        occurrence.schedule(series, date);
        occurrence.attachSource(series.getSourceUrl());
        return new TodoResponseDto(todoRepository.save(occurrence));
    }

    @Transactional
    public TodoResponseDto updateDueDate(Long id, LocalDate dueDate, Member member) {
        return updateDates(id, null, dueDate, member);
    }

    @Transactional
    public TodoResponseDto updateDates(Long id, LocalDate startDate, LocalDate dueDate, Member member) {
        Todo todo = findOwnedTodo(id, member);
        todo.changeDates(startDate, dueDate);
        return new TodoResponseDto(todo);
    }

    @Transactional
    public TodoResponseDto update(Long id, String content, Member member) {
        Todo todo = findOwnedTodo(id, member);
        todo.changeContent(Todo.validateContent(content));

        return new TodoResponseDto(todo);
    }

    @Transactional
    public TodoResponseDto updateCompletion(Long id, Boolean completed, Member member) {
        Todo todo = findOwnedTodo(id, member);
        if (completed == null) throw new IllegalArgumentException("완료 여부를 선택해주세요");

        boolean newlyCompleted = completed && !todo.isCompleted();
        todo.changeCompleted(completed);
        if (newlyCompleted) activityEvents.publishEvent(Activity.personal(Kind.TODO, member.getId()));

        return new TodoResponseDto(todo);
    }

    @Transactional
    public void delete(Long id, Member member) {
        todoRepository.delete(findOwnedTodo(id, member));
    }

    @Transactional
    public void deleteByMember(Member member) {
        requireMember(member);
        todoRepository.deleteByMember(member);
    }

    private Todo findOwnedTodo(Long id, Member member) {
        requireMember(member);
        if (id == null || id < 1) throw new ResourceNotFoundException("존재하지 않는 할 일입니다");

        return todoRepository.findByIdAndMember(id, member)
                .orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 할 일입니다"));
    }

    private void requireMember(Member member) {
        if (member == null || member.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다");
        }
    }
}

package spring.study.todo.dto;

import spring.study.todo.entity.Todo;
import spring.study.todo.entity.TodoFrequency;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TodoResponseDto(Long id, String content, boolean completed, LocalDateTime registerTime,
                              LocalDateTime completedAt, LocalDate dueDate, String sourceUrl, Long seriesId,
                              TodoFrequency frequency, boolean repeatActive) {
    public TodoResponseDto(Long id, String content, boolean completed, LocalDateTime registerTime,
                           LocalDateTime completedAt, LocalDate dueDate) {
        this(id, content, completed, registerTime, completedAt, dueDate, null, null, null, false);
    }

    public TodoResponseDto(Todo todo) {
        this(todo.getId(), todo.getContent(), todo.isCompleted(), todo.getRegisterTime(), todo.getCompletedAt(),
                todo.getDueDate(), todo.getSourceUrl(), todo.getSeries() == null ? null : todo.getSeries().getId(),
                todo.getSeries() == null ? null : todo.getSeries().getFrequency(),
                todo.getSeries() != null && todo.getSeries().getNextDue() != null);
    }
}

package spring.study.todo.dto;

import spring.study.todo.entity.Todo;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TodoResponseDto(Long id, String content, boolean completed, LocalDateTime registerTime,
                              LocalDateTime completedAt, LocalDate dueDate, String sourceUrl) {
    public TodoResponseDto(Long id, String content, boolean completed, LocalDateTime registerTime,
                           LocalDateTime completedAt, LocalDate dueDate) {
        this(id, content, completed, registerTime, completedAt, dueDate, null);
    }

    public TodoResponseDto(Todo todo) {
        this(todo.getId(), todo.getContent(), todo.isCompleted(), todo.getRegisterTime(), todo.getCompletedAt(),
                todo.getDueDate(), todo.getSourceUrl());
    }
}

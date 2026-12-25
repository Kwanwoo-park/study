package spring.study.todo.dto;

import java.time.LocalDate;

public record TodoDueDateRequestDto(LocalDate dueDate, LocalDate startDate) {
}

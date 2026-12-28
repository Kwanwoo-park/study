package spring.study.todo.component;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import spring.study.common.time.ServiceTime;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.service.TodoService;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

@Component
@RequiredArgsConstructor
public class WeekReview {
    private final DiaryService diaryService;
    private final TodoService todoService;

    public Week load(Member member, int weeksAgo) {
        int offset = Math.max(0, Math.min(weeksAgo, 52));
        LocalDate start = ServiceTime.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(offset);
        LocalDate end = start.plusWeeks(1);
        return new Week(start, end.minusDays(1), offset, todoService.findCompletedForWeek(member, start, end),
                diaryService.findForWeek(member, start, end));
    }

    public record Week(LocalDate start, LocalDate end, int weeksAgo, Page<TodoResponseDto> completed,
                       Page<DiaryListResponseDto> diaries) {}
}

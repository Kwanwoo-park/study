package spring.study.todo.facade;

import spring.study.common.time.ServiceTime;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.todo.service.TodoService;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class WeekReviewFacade {
    private final DiaryService diaryService;
    private final TodoService todoService;

    public ResponseEntity<?> api(Member member, int weeksAgo) {
        var review = load(member, weeksAgo);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "period", review.start() + " ~ " + review.end(), "completedCount", review.completed().getTotalElements(),
                "diaryCount", review.diaries().getTotalElements(), "todos", review.completed().getContent(),
                "diaries", review.diaries().getContent()));
    }

    public String week(Member member, Model model, int weeksAgo) {
        Week review = load(member, weeksAgo);
        model.addAttribute("email", member.getEmail());
        model.addAttribute("profile", member.getProfile());
        model.addAttribute("weekStart", review.start());
        model.addAttribute("weekEnd", review.end());
        model.addAttribute("weeksAgo", review.weeksAgo());
        model.addAttribute("completed", review.completed());
        model.addAttribute("diaries", review.diaries());
        return "todo/week";
    }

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

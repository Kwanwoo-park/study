package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.organizer.CalendarService;
import spring.study.playground.component.RooftopRoom;
import spring.study.studio.work.WorkspaceService;

import java.time.YearMonth;
import java.util.List;

import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
public class WorkspaceApiFacade {
    private final WorkspaceService workspace;
    private final CalendarService calendar;
    private final RooftopRoom rooftop;

    public record Review(String month, List<CalendarService.Entry> entries, long completed, long posts,
                         long diaries, long minutes) {}

    @Transactional(readOnly = true)
    public Review month(Member owner, YearMonth month) {
        List<CalendarService.Entry> entries = calendar.month(owner, month);
        WorkspaceService.Activity activity = workspace.activity(owner, month);
        long posts = entries.stream().filter(e -> "게시글".equals(e.kind())).count();
        long diaries = entries.stream().filter(e -> "일기".equals(e.kind())).count();
        return new Review(month.toString(), entries, activity.completed(), posts, diaries, activity.minutes());
    }

    @Transactional
    public void startRooftop(Member member, int minutes) {
        require(rooftop.onlineId(member.getId()) != null, "옥상에 입장한 후 시작해 주세요.");
        workspace.start(member, minutes, null, null, true);
    }
}

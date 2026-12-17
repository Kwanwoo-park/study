package spring.study.studio.work;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.HubSection;
import spring.study.member.entity.Member;
import spring.study.studio.work.WorkspaceService.Focus;
import spring.study.studio.work.WorkspaceService.Review;

import java.time.YearMonth;
import java.util.List;

import static spring.study.studio.Checks.require;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
public class Workspace {
    private final WorkspaceService workspace;
    private final Discovery discovery;

    @GetMapping("/discover")
    public List<HubSection> discover(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "") String query) {
        return discovery.load(me, query);
    }

    @GetMapping("/month")
    public Review relative(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "0") int offset) {
        require(Math.abs((long) offset) < 1200, "조회할 달을 확인해 주세요.");
        return workspace.month(me, YearMonth.from(ServiceTime.today()).plusMonths(offset));
    }

    @GetMapping("/month/{month}")
    public Review month(@AuthenticationPrincipal Member me, @PathVariable YearMonth month) {
        return workspace.month(me, month);
    }

    @GetMapping("/focus")
    public Focus focus(@AuthenticationPrincipal Member me) {
        return workspace.focus(me);
    }

    @PostMapping("/focus")
    public Focus start(@AuthenticationPrincipal Member me, @RequestParam int minutes) {
        return workspace.start(me, minutes);
    }

    @DeleteMapping("/focus")
    public void cancel(@AuthenticationPrincipal Member me) {
        workspace.cancel(me);
    }
}

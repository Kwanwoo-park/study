package spring.study.studio.work;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.time.ServiceTime;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ApiResponses.Payload;
import spring.study.member.dto.HubSection;
import spring.study.member.entity.Member;
import spring.study.studio.facade.DiscoveryApiFacade;
import spring.study.studio.facade.WorkspaceApiFacade.Review;
import spring.study.studio.facade.WorkspaceApiFacade;
import spring.study.studio.work.WorkspaceService.Focus;

import java.time.YearMonth;
import java.util.List;

import static spring.study.common.web.RequestChecks.require;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
public class Workspace {
    private final WorkspaceService workspace;
    private final DiscoveryApiFacade discovery;
    private final WorkspaceApiFacade reviews;

    @GetMapping("/discover")
    public List<HubSection> filter(@AuthenticationPrincipal Member me,@RequestParam(defaultValue="") String query,
                                   @RequestParam(defaultValue="ALL") spring.study.member.dto.SearchScope scope) {
        return discovery.load(me,query,scope);
    }

    public List<HubSection> discover(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "") String query) {
        return discovery.load(me, query);
    }

    @GetMapping("/layout")
    public WorkspaceService.Layout layout(@AuthenticationPrincipal Member me) { return workspace.layout(me); }

    @PutMapping("/layout")
    public void layout(@AuthenticationPrincipal Member me,@RequestBody WorkspaceService.Layout value) { workspace.layout(me,value); }

    @GetMapping("/month")
    public ResponseEntity<Payload<Review>> relative(
            @AuthenticationPrincipal Member me, @RequestParam(defaultValue = "0") int offset) {
        require(Math.abs((long) offset) < 1200, "조회할 달을 확인해 주세요.");
        return ApiResponses.object(reviews.month(me, YearMonth.from(ServiceTime.today()).plusMonths(offset)));
    }

    @GetMapping("/month/{month}")
    public ResponseEntity<Payload<Review>> month(@AuthenticationPrincipal Member me, @PathVariable YearMonth month) {
        return ApiResponses.object(reviews.month(me, month));
    }

    @GetMapping("/focus")
    public Focus focus(@AuthenticationPrincipal Member me) {
        return workspace.focus(me);
    }

    @PostMapping("/focus")
    public Focus start(@AuthenticationPrincipal Member me, @RequestParam int minutes) {
        return workspace.start(me, minutes);
    }

    @PostMapping("/focus/target")
    public Focus startTask(@AuthenticationPrincipal Member me,@RequestParam int minutes,@RequestParam String kind,@RequestParam Long id) {
        return workspace.start(me,minutes,kind,id,false);
    }

    @GetMapping("/focus/week")
    public List<WorkspaceService.Breakdown> week(@AuthenticationPrincipal Member me,@RequestParam(defaultValue="0") int weeksAgo) {
        return workspace.week(me,weeksAgo);
    }

    @GetMapping("/focus/targets")
    public List<WorkspaceService.Target> targets(@AuthenticationPrincipal Member me) { return workspace.targets(me); }

    @DeleteMapping("/focus")
    public void cancel(@AuthenticationPrincipal Member me) {
        workspace.cancel(me);
    }
}

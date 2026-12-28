package spring.study.studio.roof;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;
import spring.study.studio.facade.WorkspaceApiFacade;
import spring.study.studio.roof.RoofActions.*;
import java.util.Map;

@RestController
@RequestMapping("/api/studio/roof")
@RequiredArgsConstructor
public class RoofEndpoints {
    private final RoofActions actions;
    private final WorkspaceApiFacade workspace;

    @GetMapping
    public Profile profile(@AuthenticationPrincipal Member me) {
        return actions.profile(me);
    }

    @PostMapping
    public Map<String,String> change(@AuthenticationPrincipal Member me,@RequestBody Change c) {
        return actions.change(me, c);
    }

    @GetMapping("/visit/{owner}")
    public Visit visit(@AuthenticationPrincipal Member me,@PathVariable long owner) {
        return actions.visit(me, owner);
    }

    @PostMapping("/visit/{owner}")
    public Visit sign(@AuthenticationPrincipal Member me,@PathVariable long owner,@RequestBody GuestMessage request) {
        return actions.sign(me,owner,request.body());
    }

    @GetMapping("/guests")
    public java.util.List<Guest> guests(@AuthenticationPrincipal Member me) { return actions.guests(me); }

    @DeleteMapping("/guests/{id}")
    public void removeGuest(@AuthenticationPrincipal Member me,@PathVariable long id) { actions.removeGuest(me,id); }

    @GetMapping("/common")
    public Common common(@AuthenticationPrincipal Member me) { return actions.common(me); }

    @PutMapping("/common")
    public void decorate(@AuthenticationPrincipal Member me,@RequestBody Place edit) { actions.place(me,edit); }

    @PostMapping("/study")
    public void start(@AuthenticationPrincipal Member me,@RequestParam int minutes) { workspace.startRooftop(me, minutes); }

    @GetMapping("/raid")
    public Raid.View state(@AuthenticationPrincipal Member me) {
        return actions.state(me);
    }

    @PostMapping("/raid")
    public Raid.View turn(@AuthenticationPrincipal Member me,@RequestBody Turn turn) {
        return actions.turn(me, turn);
    }
}

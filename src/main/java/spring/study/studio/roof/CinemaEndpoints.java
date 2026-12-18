package spring.study.studio.roof;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;
import spring.study.studio.roof.Cinema.*;

@RestController
@RequestMapping("/api/studio/roof/cinema")
@RequiredArgsConstructor
public class CinemaEndpoints {
    private final Cinema actions;

    @GetMapping
    public State state(@AuthenticationPrincipal Member me) {
        return actions.state(me);
    }

    @PostMapping
    public State change(@AuthenticationPrincipal Member me,@RequestBody Command cmd) {
        return actions.change(me, cmd);
    }
}

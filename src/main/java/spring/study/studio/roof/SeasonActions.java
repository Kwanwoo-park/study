package spring.study.studio.roof;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import spring.study.member.entity.Member;
import spring.study.playground.component.RooftopSeason;

import java.util.List;

@RestController
@RequestMapping("/api/studio/roof")
@RequiredArgsConstructor
public class SeasonActions {
    private final RooftopSeason season;

    @GetMapping("/season")
    public RooftopSeason.Table table(@AuthenticationPrincipal Member viewer) {
        return season.table(viewer.getId());
    }

    @GetMapping("/live")
    public List<?> live(@AuthenticationPrincipal Member viewer) {
        return season.watch(viewer.getId());
    }
}

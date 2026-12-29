package spring.study.studio;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import spring.study.common.web.MemberNavigation;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;

import java.util.Map;

@Controller
@lombok.RequiredArgsConstructor
public class StudioPage {
    @GetMapping("/api/studio/token") @ResponseBody
    public Map<String,String> token(CsrfToken token) { return Map.of("token", token.getToken()); }

    @GetMapping("/api/studio/maintenance") @ResponseBody
    public spring.study.studio.ops.Maintenance.Plan plan() { return maintenance.current(); }

    private final spring.study.studio.ops.Maintenance maintenance;

    @GetMapping("/studio")
    public String page(@AuthenticationPrincipal Member member, Model model) {
        MemberNavigation.addTo(model, member);
        model.addAttribute("draftOwnerId", member.getId());
        model.addAttribute("admin", member.getRole() == spring.study.member.entity.Role.ADMIN);
        return "studio/index";
    }
}

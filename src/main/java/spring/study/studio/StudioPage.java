package spring.study.studio;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;

import java.util.Map;

@Controller
public class StudioPage {
    @GetMapping("/api/studio/token") @ResponseBody
    public Map<String,String> token(CsrfToken token) { return Map.of("token", token.getToken()); }

    @GetMapping("/studio")
    public String page(@AuthenticationPrincipal Member member, Model model) {
        model.addAttribute("email", member.getEmail());
        model.addAttribute("profile", member.getProfile());
        model.addAttribute("admin", member.getRole() == spring.study.member.entity.Role.ADMIN);
        return "studio/index";
    }
}

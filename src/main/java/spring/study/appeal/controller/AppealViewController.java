package spring.study.appeal.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
public class AppealViewController {
    private final JwtManager jwtManager;

    @GetMapping("/appeal")
    public String appeal(Model model,
                         @RequestParam(defaultValue = "") String email) {
        Member member = jwtManager.getLoginMember();
        if (member != null) {
            MemberNavigation.addTo(model, member);
            return "appeal/history";
        }
        model.addAttribute("email", email.trim());
        return "appeal/form";
    }
}

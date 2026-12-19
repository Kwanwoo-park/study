package spring.study.forbidden.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@Controller
@RequestMapping("/forbidden")
public class ForbiddenViewController {
    private final JwtManager jwtManager;

    @GetMapping("/list")
    public String forbiddenList(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/forbidden/list";

        MemberNavigation.addTo(model, member);

        return "forbidden/list";
    }
}

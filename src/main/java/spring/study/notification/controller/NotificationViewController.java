package spring.study.notification.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@Controller
@RequestMapping("/notification")
public class NotificationViewController {
    private final JwtManager jwtManager;

    @GetMapping("/list")
    public String getNotification(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/notification/list";

        model.addAttribute("member", member);

        return "notification/list";
    }
}

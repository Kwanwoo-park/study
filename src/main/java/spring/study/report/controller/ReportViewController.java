package spring.study.report.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@RequestMapping("/report")
public class ReportViewController {
    private final JwtManager jwtManager;

    @GetMapping
    public String getReportPage(
            Model model,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String targetId) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/report";

        MemberNavigation.addTo(model, member);
        model.addAttribute("targetType", targetType);
        model.addAttribute("targetId", targetId);

        return "report/form";
    }

    @GetMapping("/my")
    public String getMyReportPage(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/report/my";

        MemberNavigation.addTo(model, member);

        return "report/my";
    }
}

package spring.study.memo.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@Controller
@RequestMapping("/memos")
public class MemoViewController {
    @GetMapping("")
    public String page(HttpServletResponse response, @AuthenticationPrincipal Member me, Model model) {
        if (me != null) {
            MemberNavigation.addTo(model, me);
            model.addAttribute("draftOwnerId", me.getId());
        }
        response.setHeader("Cache-Control", "no-store");
        return "memo/memos";
    }
}

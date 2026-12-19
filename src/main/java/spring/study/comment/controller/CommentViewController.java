package spring.study.comment.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@Controller
@RequestMapping("/comment")
public class CommentViewController {
    private final JwtManager jwtManager;

    @GetMapping("")
    public String getComments(Model model, @RequestParam Long id) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/comment?id=" + id;

        model.addAttribute("member", member.getEmail());
        MemberNavigation.addTo(model, member);
        model.addAttribute("boardId", id);

        return "comment/list";
    }
}

package spring.study.follow.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@Controller
@RequestMapping("/follow")
public class FollowViewController {
    private final JwtManager jwtManager;

    @GetMapping("/follower")
    public String follower(Model model, MemberRequestDto memberRequestDto) {
        return list(model, memberRequestDto.getEmail(), "follower", "팔로워");
    }

    @GetMapping("/following")
    public String following(Model model, MemberRequestDto memberRequestDto) {
        return list(model, memberRequestDto.getEmail(), "following", "팔로잉");
    }

    private String list(Model model, String email, String mode, String title) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/follow/" + mode + (email == null ? "" : "?email=" + email);

        model.addAttribute("targetEmail", email == null || email.isBlank() ? member.getEmail() : email);
        model.addAttribute("mode", mode);
        model.addAttribute("title", title);
        MemberNavigation.addTo(model, member);
        return "follow/list";
    }
}

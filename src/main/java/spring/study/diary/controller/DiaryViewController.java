package spring.study.diary.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.common.service.JwtManager;
import spring.study.diary.facade.DiaryViewFacade;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@RequestMapping("/diary")
public class DiaryViewController {
    private final DiaryViewFacade views;
    private final JwtManager jwtManager;

    @GetMapping("/write")
    public String write(@RequestParam(required = false) Long id, Model model) {
        Member member = jwtManager.getLoginMember();

        if (member == null) {
            return "redirect:/member/login?error=true&exception=Not Found&url=/diary/write";
        }

        return views.write(id, member, model);
    }

    @GetMapping({"", "/list"})
    public String list(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) {
            return "redirect:/member/login?error=true&exception=Not Found&url=/diary/list";
        }

        return views.list(member, model);
    }
}

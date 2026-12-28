package spring.study.diary.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.diary.facade.DiaryApiFacade;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@RequestMapping("/diary")
public class DiaryViewController {
    private final DiaryApiFacade diaryFacade;
    private final JwtManager jwtManager;

    @GetMapping("/write")
    public String write(@RequestParam(required = false) Long id, Model model) {
        Member member = jwtManager.getLoginMember();

        if (member == null) {
            return "redirect:/member/login?error=true&exception=Not Found&url=/diary/write";
        }

        MemberNavigation.addTo(model, member);
        model.addAttribute("draftOwnerId", member.getId());
        if (id != null) {
            model.addAttribute("diary", diaryFacade.findDetail(id, member));
        }

        return "diary/write";
    }

    @GetMapping({"", "/list"})
    public String list(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) {
            return "redirect:/member/login?error=true&exception=Not Found&url=/diary/list";
        }

        MemberNavigation.addTo(model, member);
        long count = diaryFacade.count(member);
        model.addAttribute("diaries", diaryFacade.findByMember(member, 0, DiaryApiFacade.LIST_PAGE_SIZE));
        model.addAttribute("count", count);
        model.addAttribute("hasNext", count > DiaryApiFacade.LIST_PAGE_SIZE);

        return "diary/list";
    }
}

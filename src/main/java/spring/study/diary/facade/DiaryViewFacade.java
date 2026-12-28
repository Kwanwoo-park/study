package spring.study.diary.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.common.web.MemberNavigation;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;

import static spring.study.diary.service.DiaryService.LIST_PAGE_SIZE;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DiaryViewFacade {
    private final DiaryService diaries;

    public String write(Long id, Member member, Model model) {
        MemberNavigation.addTo(model, member);
        model.addAttribute("draftOwnerId", member.getId());
        if (id != null) model.addAttribute("diary", diaries.findDetail(id, member));
        return "diary/write";
    }

    public String list(Member member, Model model) {
        MemberNavigation.addTo(model, member);
        Page<DiaryListResponseDto> page = diaries.findPage(member, null, 0, LIST_PAGE_SIZE);
        model.addAttribute("diaries", page.getContent());
        model.addAttribute("count", page.getTotalElements());
        model.addAttribute("hasNext", page.hasNext());
        return "diary/list";
    }
}

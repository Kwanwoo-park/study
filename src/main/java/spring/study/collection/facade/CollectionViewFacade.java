package spring.study.collection.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.collection.service.CollectionService;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CollectionViewFacade {
    private final JwtManager jwtManager;
    private final CollectionService collectionService;

    public String collectionMain(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/collection";

        MemberNavigation.addWorkspaceTo(model, member);
        model.addAttribute("count", collectionService.countByMember(member));

        return "collection/collection";
    }
}

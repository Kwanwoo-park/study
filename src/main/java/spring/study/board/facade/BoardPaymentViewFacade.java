package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.board.component.BoardPurchases;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

@Service
@RequiredArgsConstructor
public class BoardPaymentViewFacade {
    private final BoardPurchases purchases;

    public String history(Model model, Member member, int page) {
        MemberNavigation.addTo(model, member);
        model.addAttribute("purchases", purchases.list(member, page));
        return "board/purchases";
    }
}

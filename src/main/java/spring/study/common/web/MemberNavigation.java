package spring.study.common.web;

import org.springframework.ui.Model;
import spring.study.member.entity.Member;

/** Attributes for fragments/common :: memberNavi, always taken from the viewer. */
public final class MemberNavigation {
    private MemberNavigation() {}

    public static void addTo(Model model, Member viewer) {
        model.addAttribute("email", viewer.getEmail());
        model.addAttribute("profile", viewer.getProfile());
    }
}

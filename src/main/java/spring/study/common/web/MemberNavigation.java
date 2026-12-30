package spring.study.common.web;

import org.springframework.ui.Model;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

/** Attributes for fragments/member-navigation :: menu, always taken from the viewer. */
public final class MemberNavigation {
    private MemberNavigation() {}

    public static void addTo(Model model, Member viewer) {
        model.addAttribute("email", viewer.getEmail());
        model.addAttribute("profile", viewer.getProfile());
    }

    public static void addWorkspaceTo(Model model, Member viewer) {
        addTo(model, viewer);
        model.addAttribute("admin", viewer.getRole() == Role.ADMIN);
    }
}

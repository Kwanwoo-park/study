package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.admin.facade.ServiceReviewViewFacade;

@Controller
@RequiredArgsConstructor
public class ServiceReviewController {
    private final ServiceReviewViewFacade review;

    @GetMapping("/admin/service-review")
    @PreAuthorize("hasRole('ADMIN')")
    public String overview(HttpServletResponse response, Model model) {
        response.setHeader("Cache-Control", "no-store");
        review.overview(model);
        model.addAttribute("adminTab", "review");
        return "admin/administrator";
    }
}

package spring.study.recommendation.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.recommendation.facade.RecommendationFacade;

@Controller
@RequiredArgsConstructor
public class RecommendationController {
    private final JwtManager auth;
    private final RecommendationFacade recommendations;

    @ModelAttribute
    void headers(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Content-Security-Policy",
                "frame-src https://www.youtube-nocookie.com https://player.vimeo.com; object-src 'none'");
    }

    @GetMapping("/recommendation")
    public String watch(@RequestParam(defaultValue = "false") boolean embedded,
                        HttpServletRequest request, Model model) {
        var viewer = auth.getLoginMember(request);
        if (viewer == null) return "redirect:/member/login?url=/recommendation";

        model.addAttribute("email", viewer.getEmail());
        model.addAttribute("profile", viewer.getProfile());
        model.addAttribute("embedded", embedded);
        model.addAttribute("video", recommendations.current());
        return "recommendation/watch";
    }

    @GetMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String settings(Model model) {
        return recommendations.settings(model);
    }

    @PostMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String update(@RequestParam(defaultValue = "") String url,
                         @RequestParam(defaultValue = "false") boolean preview, Model model) {
        return recommendations.update(url, preview, model);
    }

    @PostMapping("/admin/recommendation/remove")
    @PreAuthorize("hasRole('ADMIN')")
    public String remove() {
        recommendations.clear();
        return "redirect:/admin/recommendation?removed";
    }
}

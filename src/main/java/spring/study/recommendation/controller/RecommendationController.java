package spring.study.recommendation.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.facade.RecommendationApiFacade;
import spring.study.recommendation.facade.RecommendationViewFacade;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Controller
@RequiredArgsConstructor
public class RecommendationController {
    private final JwtManager auth;
    private final RecommendationApiFacade api;
    private final RecommendationViewFacade views;

    @ModelAttribute
    void headers(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Content-Security-Policy",
                "frame-src https://www.youtube-nocookie.com https://player.vimeo.com; object-src 'none'");
    }

    @PostMapping("/recommendation/{id}/save")
    @ResponseBody
    public ResponseEntity<Void> save(@PathVariable int id, @RequestParam boolean saved) {
        Member viewer = auth.getLoginMember();
        if (viewer == null) return ResponseEntity.status(401).build();
        return api.setSaved(viewer.getId(), id, saved);
    }

    @GetMapping("/recommendation")
    public String watch(@RequestParam(defaultValue = "false") boolean embedded,
                        @RequestParam(defaultValue = "false") boolean saved,
                        @RequestParam(required = false) Integer id,
                        @RequestParam(defaultValue = "0") int page, Model model) {
        Member viewer = auth.getLoginMember();
        if (viewer == null) {
            if (id == null) return "redirect:/member/login?url=/recommendation";
            String target = "/recommendation?id=" + id + "&page=" + page;
            return "redirect:/member/login?url=" + URLEncoder.encode(target, StandardCharsets.UTF_8);
        }

        MemberNavigation.addTo(model, viewer);
        model.addAttribute("embedded", embedded);
        return views.watch(id, page, model, viewer.getId(), saved);
    }

    @PostMapping("/recommendation/{id}/view")
    @ResponseBody
    public ResponseEntity<Long> recordView(@PathVariable int id) {
        Member viewer = auth.getLoginMember();
        if (viewer == null) return ResponseEntity.status(401).build();
        return api.recordView(id, viewer.getId());
    }

    @GetMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String settings(@RequestParam(required = false) Integer edit,
                           @RequestParam(defaultValue = "0") int page, Model model) {
        return views.settings(edit, page, model);
    }

    @PostMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String update(@ModelAttribute("draft") VideoForm draft,
                         @RequestParam(defaultValue = "false") boolean preview,
                         @RequestParam(defaultValue = "0") int page, Model model) {
        return views.update(draft, preview, page, model);
    }

    @PostMapping("/admin/recommendation/remove")
    @PreAuthorize("hasRole('ADMIN')")
    public String remove(@RequestParam(required = false) Integer id, @RequestParam(defaultValue = "0") int page) {
        return views.remove(id, page);
    }
}

package spring.study.recommendation.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.facade.RecommendationFacade;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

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

    @PostMapping("/recommendation/{id}/save")
    @ResponseBody
    public ResponseEntity<Void> save(@PathVariable int id, @RequestParam boolean saved, HttpServletRequest request) {
        var viewer = auth.getLoginMember(request);
        if (viewer == null) return ResponseEntity.status(401).build();
        if (!recommendations.setSaved(viewer.getId(), id, saved)) {
            return spring.study.common.component.BusinessResponse.VIDEO_MISSING.expected(ResponseEntity.notFound().build());
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/recommendation")
    public String watch(@RequestParam(defaultValue = "false") boolean embedded,
                        @RequestParam(defaultValue = "false") boolean saved,
                        @RequestParam(required = false) Integer id,
                        @RequestParam(defaultValue = "0") int page,
                        HttpServletRequest request, Model model) {
        var viewer = auth.getLoginMember(request);
        if (viewer == null) {
            if (id == null) return "redirect:/member/login?url=/recommendation";
            String target = "/recommendation?id=" + id + "&page=" + page;
            return "redirect:/member/login?url=" + URLEncoder.encode(target, StandardCharsets.UTF_8);
        }

        model.addAttribute("email", viewer.getEmail());
        model.addAttribute("profile", viewer.getProfile());
        model.addAttribute("embedded", embedded);
        return recommendations.watch(id, page, model, viewer.getId(), saved);
    }

    @PostMapping("/recommendation/{id}/view")
    @ResponseBody
    public ResponseEntity<Long> recordView(@PathVariable int id, HttpServletRequest request) {
        var viewer = auth.getLoginMember(request);
        if (viewer == null) return ResponseEntity.status(401).build();
        return recommendations.recordView(id, viewer.getId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String settings(@RequestParam(required = false) Integer edit,
                           @RequestParam(defaultValue = "0") int page, Model model) {
        return recommendations.settings(edit, page, model);
    }

    @PostMapping("/admin/recommendation")
    @PreAuthorize("hasRole('ADMIN')")
    public String update(@ModelAttribute("draft") VideoForm draft,
                         @RequestParam(defaultValue = "false") boolean preview,
                         @RequestParam(defaultValue = "0") int page, Model model) {
        return recommendations.update(draft, preview, page, model);
    }

    @PostMapping("/admin/recommendation/remove")
    @PreAuthorize("hasRole('ADMIN')")
    public String remove(@RequestParam(required = false) Integer id, @RequestParam(defaultValue = "0") int page) {
        return recommendations.remove(id, page);
    }
}

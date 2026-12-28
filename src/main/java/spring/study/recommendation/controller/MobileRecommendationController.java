package spring.study.recommendation.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.facade.RecommendationApiFacade;
import spring.study.recommendation.facade.RecommendationApiFacade.Catalog;

// Use the same authentication, cookie CSRF filters and write validation as the web catalog.
@RestController
@RequiredArgsConstructor
public class MobileRecommendationController {
    private final JwtManager auth;
    private final RecommendationApiFacade api;

    @GetMapping(value = "/recommendation", params = "native")
    public ResponseEntity<ApiResponses.Payload<Catalog>> catalog(@RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer id, @RequestParam(defaultValue = "false") boolean saved,
            CsrfToken csrf) {
        Member viewer = auth.getLoginMember();
        if (viewer == null) return ResponseEntity.status(401).build();
        return api.catalog(viewer.getId(), page, id, saved, csrf.getToken());
    }

    @GetMapping(value = "/admin/recommendation", params = "native")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponses.Payload<Catalog>> manage(@RequestParam(defaultValue = "0") int page, CsrfToken csrf) {
        return api.adminCatalog(page, csrf.getToken());
    }

    @PostMapping(value = "/admin/recommendation/preview", params = "native", consumes = "application/json")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> preview(@RequestBody VideoForm draft) {
        return api.preview(draft);
    }

    @PostMapping(value = "/admin/recommendation", params = "native", consumes = "application/json")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> save(@RequestBody VideoForm draft) {
        return api.save(draft);
    }

    @PostMapping(value = "/admin/recommendation/remove", params = "native")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> remove(@RequestParam int id) {
        return api.remove(id);
    }
}

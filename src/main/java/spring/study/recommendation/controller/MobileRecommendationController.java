package spring.study.recommendation.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.facade.RecommendationApiFacade;
import spring.study.recommendation.facade.RecommendationApiFacade.Catalog;

import java.util.Map;

// Use the same authentication, cookie CSRF filters and write validation as the web catalog.
@RestController
@RequiredArgsConstructor
public class MobileRecommendationController {
    private final JwtManager auth;
    private final RecommendationApiFacade editor;

    @GetMapping(value = "/recommendation", params = "native")
    public ResponseEntity<Catalog> catalog(@RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer id, @RequestParam(defaultValue = "false") boolean saved,
            CsrfToken csrf) {
        var viewer = auth.getLoginMember();
        if (viewer == null) return ResponseEntity.status(401).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(editor.catalog(viewer.getId(), page, id, saved, csrf.getToken()));
    }

    @GetMapping(value = "/admin/recommendation", params = "native")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Catalog> manage(@RequestParam(defaultValue = "0") int page, CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(editor.adminCatalog(page, csrf.getToken()));
    }

    @PostMapping(value = "/admin/recommendation", params = "native", consumes = "application/json")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> save(@RequestBody VideoForm draft) {
        var model = new ExtendedModelMap();
        var result = editor.update(draft, false, 0, model);
        if (model.get("error") instanceof String error) return ResponseEntity.badRequest().body(Map.of("message", error));
        if (result.endsWith("?missing")) return ResponseEntity.notFound().build();
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/admin/recommendation/remove", params = "native")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> remove(@RequestParam int id) {
        return editor.remove(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}

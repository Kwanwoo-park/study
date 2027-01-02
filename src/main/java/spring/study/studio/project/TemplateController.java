package spring.study.studio.project;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ApiResponses.Payload;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.UUID;

import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@RestController
@RequestMapping("/api/studio/templates")
@RequiredArgsConstructor
public class TemplateController {
    private final TemplateLibrary templates;
    private final ModerationPolicy moderation;
    private final TemplateStoreApiFacade store;

    @GetMapping
    public List<TemplateLibrary.Summary> list(@AuthenticationPrincipal Member me) {
        return templates.list(me);
    }

    @PostMapping
    public long create(@AuthenticationPrincipal Member me, @RequestBody TemplateLibrary.Document input) {
        return templates.save(me, null, input);
    }

    @GetMapping("/{id}")
    public TemplateLibrary.Document get(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return templates.own(me, id);
    }

    @GetMapping("/shared/{key}")
    public TemplateLibrary.Offer shared(@AuthenticationPrincipal Member me, @PathVariable UUID key) {
        return templates.offer(me, key);
    }

    @GetMapping("/store")
    public List<TemplateStoreApiFacade.Listing> store(@AuthenticationPrincipal Member me,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page) {
        return store.store(me, q, page);
    }

    @GetMapping("/orders")
    public List<TemplateStoreApiFacade.Order> history(@AuthenticationPrincipal Member me,
            @RequestParam(defaultValue = "false") boolean sales, @RequestParam(defaultValue = "0") int page) {
        return store.history(me, sales, page);
    }

    @GetMapping("/preview")
    public List<TemplatePlan.Step> preview(@AuthenticationPrincipal Member me,
            @RequestParam(required = false) Long templateId, @RequestParam(required = false) UUID key,
            @RequestParam java.time.LocalDate start, @RequestParam(required = false) Long templateRevision) {
        return templates.preview(me, templateId, key, start, templateRevision);
    }

    @PutMapping("/{id}/settings")
    public void settings(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateLibrary.Settings input) {
        templates.settings(me, id, input);
    }

    @GetMapping("/{id}/versions")
    public List<TemplateLibrary.Snapshot> versions(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return templates.revisions(me, id);
    }

    @GetMapping("/{id}/versions/{snapshot}")
    public TemplateLibrary.Document snapshot(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long snapshot) {
        return templates.snapshot(me, id, snapshot);
    }

    @PutMapping("/{id}/settlement")
    public void settlement(@AuthenticationPrincipal Member me, @PathVariable long id,
                           @RequestBody TemplateStoreApiFacade.Settlement input) {
        store.settlement(me, id, input);
    }

    @GetMapping("/sales")
    public ResponseEntity<Payload<TemplateStoreApiFacade.Dashboard>> sales(@AuthenticationPrincipal Member me,
            @RequestParam java.time.LocalDate from, @RequestParam java.time.LocalDate to) {
        return ApiResponses.object(store.sales(me, from, to));
    }

    @GetMapping("/shared/{key}/reviews")
    public List<TemplateStoreApiFacade.Review> reviews(@AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestParam(defaultValue = "0") int page) {
        return store.reviews(me, key, page);
    }

    @PutMapping("/orders/{id}/review")
    public void review(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateStoreApiFacade.Feedback input) {
        if (input.rating() != 0)
            require(moderation.validate(text(input.text(), 400), me) == 0, "리뷰를 확인해 주세요.");
        store.review(me, id, input);
    }

    @GetMapping("/orders/{id}/refund")
    public List<TemplateStoreApiFacade.RefundEvent> refunds(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return store.refunds(me, id);
    }

    @PostMapping("/orders/{id}/refund")
    public void refund(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateStoreApiFacade.Refund input) {
        store.refund(me, id, input);
    }

    @PutMapping("/{id}/sale")
    public void publish(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateStoreApiFacade.Sale input) {
        TemplateLibrary.Document doc = templates.own(me, id);
        TemplateLibrary.checkRevision(doc.revision(), input.revision());
        String preview = text(input.preview(), 120);
        require(moderation.validate(doc.title() + "\n" + preview + "\n" + doc.body(), me) == 0, "판매할 내용을 확인해 주세요.");
        store.publish(me, id, input);
    }

    @PostMapping("/shared/{key}/purchase")
    public ResponseEntity<Payload<TemplateStoreApiFacade.Receipt>> buy(
            @AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestBody TemplateStoreApiFacade.Buy input) {
        return ApiResponses.object(store.buy(me, key, input));
    }

    @PutMapping("/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateLibrary.Document input) {
        templates.save(me, id, input);
    }

    @PutMapping("/{id}/share")
    public void share(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateLibrary.Share input) {
        if (input.shared()) {
            TemplateLibrary.Document doc = templates.own(me, id);
            TemplateLibrary.checkRevision(doc.revision(), input.revision());
            require(moderation.validate(doc.title() + "\n" + doc.body(), me) == 0, "공유할 내용을 확인해 주세요.");
        }
        templates.share(me, id, input);
    }

    @DeleteMapping("/{id}")
    public void delete(@AuthenticationPrincipal Member me, @PathVariable long id) {
        templates.delete(me, id);
    }
}

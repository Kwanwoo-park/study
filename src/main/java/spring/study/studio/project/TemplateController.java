package spring.study.studio.project;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.component.ModerationPolicy;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.UUID;

import static spring.study.studio.Checks.require;

@RestController
@RequestMapping("/api/studio/templates")
@RequiredArgsConstructor
public class TemplateController {
    private final TemplateLibrary templates;
    private final ModerationPolicy moderation;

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

    @GetMapping("/preview")
    public List<TemplatePlan.Step> preview(@AuthenticationPrincipal Member me,
            @RequestParam(required = false) Long templateId, @RequestParam(required = false) UUID key,
            @RequestParam java.time.LocalDate start) {
        return templates.preview(me, templateId, key, start);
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

    @PutMapping("/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateLibrary.Document input) {
        templates.save(me, id, input);
    }

    @PutMapping("/{id}/share")
    public void share(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody TemplateLibrary.Share input) {
        if (input.shared()) {
            var doc = templates.own(me, id);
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

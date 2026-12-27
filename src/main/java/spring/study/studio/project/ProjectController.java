package spring.study.studio.project;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;

import java.util.List;

@RestController
@RequestMapping("/api/studio/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectFacade projects;

    @PutMapping("/{id}/editors")
    public List<String> editing(@AuthenticationPrincipal Member me, @PathVariable long id,
                                @RequestBody ProjectEditors.Session session) {
        return projects.editing(me,id,session);
    }

    @GetMapping
    public List<ProjectFacade.Summary> list(@AuthenticationPrincipal Member me) {
        return projects.list(me);
    }

    @PostMapping
    public long create(@AuthenticationPrincipal Member me, @RequestBody ProjectFacade.Create input) {
        return projects.create(me, input);
    }

    @GetMapping("/{id}")
    public ProjectFacade.Details detail(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.detail(me, id);
    }

    @PutMapping("/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectFacade.Note input) {
        projects.update(me, id, input);
    }

    @GetMapping("/{id}/history")
    public List<ProjectFacade.Change> history(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.history(me,id);
    }

    @PutMapping("/{id}/archive")
    public void archive(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectFacade.Archive input) {
        projects.archive(me,id,input);
    }

    @GetMapping("/{id}/template")
    public TemplateLibrary.Document template(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.export(me,id);
    }

    @GetMapping("/{id}/drafts")
    public List<ProjectFacade.Draft> drafts(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.drafts(me,id);
    }

    @PutMapping("/{id}/drafts")
    public void draft(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectFacade.Draft input) {
        projects.draft(me,id,input);
    }

    @DeleteMapping("/{id}/drafts/{key}")
    public void discard(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable java.util.UUID key) {
        projects.discard(me,id,key);
    }

    @PutMapping("/{id}/cards/{itemId}/description")
    public void describe(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId,
                         @RequestBody ProjectFacade.CardEdit input) {
        projects.cardDescription(me,id,itemId,input);
    }

    @PutMapping("/{id}/cards/{itemId}/position")
    public void position(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId,
                         @RequestBody ProjectFacade.Position input) {
        projects.position(me,id,itemId,input);
    }

    @DeleteMapping("/{id}")
    public void delete(@AuthenticationPrincipal Member me, @PathVariable long id) {
        projects.delete(me, id);
    }

    @PostMapping("/{id}/cards")
    public void add(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectFacade.NewCard input) {
        projects.add(me, id, input);
    }

    @PutMapping("/{id}/cards/{itemId}")
    public void move(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId, @RequestBody ProjectFacade.Move input) {
        projects.move(me, id, itemId, input);
    }

    @GetMapping("/{id}/available")
    public List<ProjectFacade.Candidate> available(@AuthenticationPrincipal Member me, @PathVariable long id,
                                                   @RequestParam(defaultValue = "0") int page) {
        return projects.available(me, id, page);
    }

    @PostMapping("/{id}/links")
    public void attach(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectFacade.Attach input) {
        projects.attach(me, id, input);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public void unlink(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId) {
        projects.unlink(me, id, itemId);
    }
}

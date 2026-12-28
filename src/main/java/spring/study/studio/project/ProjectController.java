package spring.study.studio.project;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ApiResponses.Payload;
import spring.study.member.entity.Member;

import java.util.List;

@RestController
@RequestMapping("/api/studio/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectApiFacade projects;

    @PutMapping("/{id}/editors")
    public List<String> editing(@AuthenticationPrincipal Member me, @PathVariable long id,
                                @RequestBody ProjectEditors.Session session) {
        return projects.editing(me,id,session);
    }

    @GetMapping
    public List<ProjectApiFacade.Summary> list(@AuthenticationPrincipal Member me) {
        return projects.list(me);
    }

    @PostMapping
    public long create(@AuthenticationPrincipal Member me, @RequestBody ProjectApiFacade.Create input) {
        return projects.create(me, input);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Payload<ProjectApiFacade.Details>> detail(
            @AuthenticationPrincipal Member me, @PathVariable long id) {
        return ApiResponses.object(projects.detail(me, id));
    }

    @PutMapping("/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectApiFacade.Note input) {
        projects.update(me, id, input);
    }

    @GetMapping("/{id}/history")
    public List<ProjectApiFacade.Change> history(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.history(me,id);
    }

    @PutMapping("/{id}/archive")
    public void archive(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectApiFacade.Archive input) {
        projects.archive(me,id,input);
    }

    @GetMapping("/{id}/template")
    public ResponseEntity<Payload<TemplateLibrary.Document>> template(
            @AuthenticationPrincipal Member me, @PathVariable long id) {
        return ApiResponses.object(projects.export(me, id));
    }

    @GetMapping("/{id}/drafts")
    public List<ProjectApiFacade.Draft> drafts(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return projects.drafts(me,id);
    }

    @PutMapping("/{id}/drafts")
    public void draft(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectApiFacade.Draft input) {
        projects.draft(me,id,input);
    }

    @DeleteMapping("/{id}/drafts/{key}")
    public void discard(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable java.util.UUID key) {
        projects.discard(me,id,key);
    }

    @PutMapping("/{id}/cards/{itemId}/description")
    public void describe(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId,
                         @RequestBody ProjectApiFacade.CardEdit input) {
        projects.cardDescription(me,id,itemId,input);
    }

    @PutMapping("/{id}/cards/{itemId}/position")
    public void position(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId,
                         @RequestBody ProjectApiFacade.Position input) {
        projects.position(me,id,itemId,input);
    }

    @DeleteMapping("/{id}")
    public void delete(@AuthenticationPrincipal Member me, @PathVariable long id) {
        projects.delete(me, id);
    }

    @PostMapping("/{id}/cards")
    public void add(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectApiFacade.NewCard input) {
        projects.add(me, id, input);
    }

    @PutMapping("/{id}/cards/{itemId}")
    public void move(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId, @RequestBody ProjectApiFacade.Move input) {
        projects.move(me, id, itemId, input);
    }

    @GetMapping("/{id}/available")
    public List<ProjectApiFacade.Candidate> available(@AuthenticationPrincipal Member me, @PathVariable long id,
                                                   @RequestParam(defaultValue = "0") int page) {
        return projects.available(me, id, page);
    }

    @PostMapping("/{id}/links")
    public void attach(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody ProjectApiFacade.Attach input) {
        projects.attach(me, id, input);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public void unlink(@AuthenticationPrincipal Member me, @PathVariable long id, @PathVariable long itemId) {
        projects.unlink(me, id, itemId);
    }
}

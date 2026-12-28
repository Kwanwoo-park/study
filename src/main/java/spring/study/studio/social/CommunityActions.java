package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.dto.Reactions;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ApiResponses.Payload;
import spring.study.member.entity.Member;
import spring.study.studio.facade.CollaborationFacade;
import spring.study.studio.facade.ReactionApiFacade;

import java.util.List;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
public class CommunityActions {
    private final RoomCollaboration collaboration;
    private final CollaborationFacade tasks;
    private final MemberInteractions interactions;
    private final ReactionApiFacade reactions;

    public record Delegation(String role,Long member) {}

    @PutMapping("/rooms/{code}/roles")
    public void delegate(@AuthenticationPrincipal Member me,@PathVariable String code,@RequestBody Delegation edit) {
        collaboration.delegate(me,code,edit.role(),edit.member());
    }

    @PatchMapping("/tasks/{id}")
    public void edit(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody TaskChange change) {
        tasks.editTask(me,id,change);
    }
    public record Note(String body) {}

    @GetMapping("/rooms")
    public List<RoomAccess.Room> rooms(@AuthenticationPrincipal Member me) {
        return collaboration.rooms(me);
    }

    @GetMapping("/rooms/{code}")
    public RoomCollaboration.Details detail(@AuthenticationPrincipal Member me, @PathVariable String code) {
        return collaboration.detail(me, code);
    }

    @GetMapping("/rooms/{code}/resources")
    public List<RoomAccess.Resource> resources(@AuthenticationPrincipal Member me, @PathVariable String code, @RequestParam(defaultValue = "0") int page) {
        return collaboration.resources(me, code, page);
    }

    @PutMapping("/rooms/{code}/notice")
    public void notice(@AuthenticationPrincipal Member me, @PathVariable String code, @RequestBody Note edit) {
        collaboration.notice(me, code, edit.body());
    }

    @PutMapping("/pins/{id}")
    public void pin(@AuthenticationPrincipal Member me, @PathVariable String id, @RequestParam boolean pinned) {
        collaboration.pin(me, id, pinned);
    }

    @PostMapping("/rooms/{code}/tasks")
    public void create(@AuthenticationPrincipal Member me, @PathVariable String code, @RequestBody TaskEdit edit) {
        tasks.createTask(me, code, edit);
    }

    @PutMapping("/tasks/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestParam boolean done) {
        collaboration.update(me, id, done);
    }

    @DeleteMapping("/tasks/{id}")
    public void remove(@AuthenticationPrincipal Member me, @PathVariable long id) {
        collaboration.remove(me, id);
    }

    @GetMapping("/saved")
    public List<RoomAccess.Saved> saved(@AuthenticationPrincipal Member me,@RequestParam(defaultValue="") String query,
                                         @RequestParam(defaultValue="0") int page) {
        return collaboration.saved(me,query,page);
    }

    @PutMapping("/saved/{id}")
    public void bookmark(@AuthenticationPrincipal Member me,@PathVariable String id,@RequestBody Note folder) {
        collaboration.save(me,id,folder.body()==null?"":folder.body());
    }

    @DeleteMapping("/saved/{id}")
    public void forget(@AuthenticationPrincipal Member me,@PathVariable String id) { collaboration.save(me,id,null); }

    @GetMapping("/muted")
    public List<RoomAccess.Person> muted(@AuthenticationPrincipal Member me) {
        return interactions.muted(me);
    }

    @PutMapping("/mute/{id}")
    public void mute(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestParam boolean mute) {
        interactions.mute(me, id, mute);
    }

    // The mobile contract accepts emoji on GET as well, but only PUT changes a reaction.
    @GetMapping("/reactions/{type}/{key}")
    public ResponseEntity<Payload<Reactions>> reactions(@AuthenticationPrincipal Member me,
            @PathVariable String type, @PathVariable String key, @RequestParam(required = false) String emoji) {
        return ApiResponses.object(reactions.reactions(me, type, key));
    }

    @PutMapping("/reactions/{type}/{key}")
    public ResponseEntity<Payload<Reactions>> react(@AuthenticationPrincipal Member me,
            @PathVariable String type, @PathVariable String key, @RequestParam(required = false) String emoji) {
        return ApiResponses.object(reactions.react(me, type, key, emoji));
    }
}

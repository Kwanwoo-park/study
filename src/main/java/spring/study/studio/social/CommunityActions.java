package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
public class CommunityActions {
    private final RoomCollaboration collaboration;
    private final MemberInteractions interactions;

    public record TaskEdit(String body, long assignee, LocalDate due) {}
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
        collaboration.create(me, code, edit.body(), edit.assignee(), edit.due());
    }

    @PutMapping("/tasks/{id}")
    public void update(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestParam boolean done) {
        collaboration.update(me, id, done);
    }

    @DeleteMapping("/tasks/{id}")
    public void remove(@AuthenticationPrincipal Member me, @PathVariable long id) {
        collaboration.remove(me, id);
    }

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
    public MemberInteractions.Reactions reactions(@AuthenticationPrincipal Member me, @PathVariable String type, @PathVariable String key, @RequestParam(required = false) String emoji) {
        return interactions.reactions(me, type, key);
    }

    @PutMapping("/reactions/{type}/{key}")
    public MemberInteractions.Reactions react(@AuthenticationPrincipal Member me, @PathVariable String type, @PathVariable String key, @RequestParam(required = false) String emoji) {
        return interactions.react(me, type, key, emoji);
    }
}

package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;
import spring.study.studio.facade.CollaborationFacade;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/studio/rooms/{code}/meetings")
@RequiredArgsConstructor
public class MeetingActions {
    private final Meetings meetings;
    private final CollaborationFacade collaboration;

    public record Edit(Long revision, String notes, LocalDateTime at) {}

    @GetMapping
    public List<Meetings.Card> list(@AuthenticationPrincipal Member viewer, @PathVariable String code, @RequestParam(defaultValue = "0") int page) {
        return meetings.list(viewer, code, page);
    }

    @GetMapping("/{id}")
    public Meetings.Card get(@AuthenticationPrincipal Member viewer,@PathVariable String code,@PathVariable long id) {
        return meetings.get(viewer,code,id);
    }

    @PostMapping("/{id}/repeat")
    public void repeat(@AuthenticationPrincipal Member viewer,@PathVariable String code,@PathVariable long id,@RequestParam int weeks) {
        collaboration.repeatMeeting(viewer,code,id,weeks);
    }

    @PutMapping("/{id}/attendance")
    public void reply(@AuthenticationPrincipal Member viewer, @PathVariable String code, @PathVariable long id, @RequestParam String answer) {
        meetings.reply(viewer, code, id, answer);
    }

    @PutMapping("/{id}")
    public void edit(@AuthenticationPrincipal Member viewer, @PathVariable String code, @PathVariable long id, @RequestBody Edit data) {
        collaboration.editMeeting(viewer, code, id, data.revision(), data.notes(), data.at());
    }
}

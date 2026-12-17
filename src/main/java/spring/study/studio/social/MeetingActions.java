package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/studio/rooms/{code}/meetings")
@RequiredArgsConstructor
public class MeetingActions {
    private final Meetings meetings;

    public record Edit(Long revision, String notes, LocalDateTime at) {}

    @GetMapping
    public List<Meetings.Card> list(@AuthenticationPrincipal Member viewer, @PathVariable String code, @RequestParam(defaultValue = "0") int page) {
        return meetings.list(viewer, code, page);
    }

    @PutMapping("/{id}/attendance")
    public void reply(@AuthenticationPrincipal Member viewer, @PathVariable String code, @PathVariable long id, @RequestParam String answer) {
        meetings.reply(viewer, code, id, answer);
    }

    @PutMapping("/{id}")
    public void edit(@AuthenticationPrincipal Member viewer, @PathVariable String code, @PathVariable long id, @RequestBody Edit data) {
        meetings.edit(viewer, code, id, data.revision(), data.notes(), data.at());
    }
}

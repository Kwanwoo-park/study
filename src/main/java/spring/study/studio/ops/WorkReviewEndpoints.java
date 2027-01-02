package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import spring.study.organizer.OrganizerJobs;
import spring.study.studio.facade.CollaborationFacade;
import spring.study.studio.social.PostScheduler;

import static spring.study.common.web.RequestChecks.require;

@RestController
@RequestMapping("/api/studio/admin/review")
@RequiredArgsConstructor
public class WorkReviewEndpoints {
    private final WorkReview review;
    private final OrganizerJobs organizer;
    private final CollaborationFacade collaboration;
    private final PostScheduler posts;
    private final OpsControls controls;

    @GetMapping
    public WorkReview.Summary summary() { return review.summary(); }

    @PostMapping("/{kind}/{id}")
    public void retry(@PathVariable String kind,@PathVariable String id) {
        require(review.waiting().stream().anyMatch(w->w.kind().equals(kind) && w.id().equals(id)),"처리가 끝났거나 대기 중인 항목이 아닙니다.");
        if (java.util.Set.of("MEETING","TASK","RSVP").contains(kind)) require(controls.flags().getOrDefault("groups",true),"모임 기능이 중지되어 있습니다.");
        switch (kind) {
            case "CHAT" -> organizer.send(id,true);
            case "POST" -> posts.process(Long.parseLong(id),true);
            case "TODO" -> organizer.remind(Long.parseLong(id));
            case "RSVP" -> collaboration.requestReplies(Long.parseLong(id));
            case "MEETING" -> collaboration.remindMeeting(Long.parseLong(id));
            case "TASK" -> collaboration.remindTask(Long.parseLong(id));
            default -> throw new IllegalArgumentException();
        }
    }
}

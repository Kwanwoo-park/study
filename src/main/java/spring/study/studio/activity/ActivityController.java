package spring.study.studio.activity;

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
@RequiredArgsConstructor
@RequestMapping("/api/studio")
public class ActivityController {
    private final ChallengeApiFacade challenges;
    private final ProfileApiFacade profiles;
    private final ModerationPolicy moderation;

    public record Participation(boolean join) {}
    public record Created(String code) {}

    @GetMapping("/challenges")
    public List<ChallengeApiFacade.Summary> list(@AuthenticationPrincipal Member me) {
        return challenges.list(me);
    }

    @PostMapping("/challenges")
    public ResponseEntity<Payload<Created>> create(@AuthenticationPrincipal Member me,
                                                    @RequestBody ChallengeApiFacade.Create input) {
        if (input.linkOpen() || input.room() != null)
            validate(me, text(input.title(), 80) + "\n" + text(input.goal(), 240));
        return ApiResponses.object(new Created(challenges.create(me, input)));
    }

    @GetMapping("/challenges/{key}")
    public ResponseEntity<Payload<ChallengeApiFacade.Detail>> detail(
            @AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestParam(defaultValue = "0") int page) {
        return ApiResponses.object(challenges.detail(me, key, page));
    }

    @PutMapping("/challenges/{key}/invite")
    public ResponseEntity<Payload<Created>> rotate(@AuthenticationPrincipal Member me, @PathVariable UUID key) {
        return ApiResponses.object(new Created(challenges.rotate(me, key)));
    }

    @PutMapping("/challenges/{key}/reminder")
    public void reminder(@AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestBody ChallengeApiFacade.Reminder input) {
        challenges.reminder(me,key,input);
    }

    @PutMapping("/challenges/{key}/participation")
    public void participate(@AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestBody Participation input) {
        challenges.participate(me, key, input.join);
    }

    @PutMapping("/challenges/{key}/today")
    public void today(@AuthenticationPrincipal Member me, @PathVariable UUID key, @RequestBody ChallengeApiFacade.Check input) {
        if (input.done() && input.note() != null && !input.note().isBlank() && challenges.shared(me, key))
            validate(me, text(input.note(), 160));
        challenges.check(me, key, input);
    }

    @PutMapping("/challenges/{key}/close")
    public void close(@AuthenticationPrincipal Member me, @PathVariable UUID key) {
        challenges.close(me, key);
    }

    @GetMapping("/activity")
    public ResponseEntity<Payload<ActivityHistory.History>> activity(
            @AuthenticationPrincipal Member me, @RequestParam(defaultValue = "all") String type) {
        return ApiResponses.object(profiles.activity(me, type));
    }

    @GetMapping("/activity/{day}")
    public List<ActivityHistory.Event> day(@AuthenticationPrincipal Member me, @PathVariable java.time.LocalDate day,
                                            @RequestParam(defaultValue = "all") String type) {
        return profiles.day(me,day,type);
    }

    @GetMapping("/profile/posts")
    public List<ProfileApiFacade.Pick> posts(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "") String q,
                                          @RequestParam(defaultValue = "0") int page) {
        return profiles.posts(me,q,page);
    }

    @GetMapping("/profile/preview")
    public ResponseEntity<Payload<ProfileApiFacade.Profile>> preview(@AuthenticationPrincipal Member me) {
        return ApiResponses.object(profiles.preview(me));
    }

    @PostMapping("/profile/preview")
    public ResponseEntity<Payload<ProfileApiFacade.Profile>> previewDraft(
            @AuthenticationPrincipal Member me, @RequestBody ProfileApiFacade.Edit input,
            @RequestParam(defaultValue = "false") boolean follower) {
        return ApiResponses.object(profiles.preview(me, input, follower));
    }

    @GetMapping("/profile")
    public ResponseEntity<Payload<ProfileApiFacade.Profile>> own(@AuthenticationPrincipal Member me) {
        return ApiResponses.object(profiles.view(me, null));
    }

    @GetMapping("/profile/{id}")
    public ResponseEntity<Payload<ProfileApiFacade.Profile>> profile(
            @AuthenticationPrincipal Member me, @PathVariable long id) {
        return ApiResponses.object(profiles.view(me, id));
    }

    @GetMapping("/profile/options")
    public ResponseEntity<Payload<ProfileApiFacade.Options>> options(@AuthenticationPrincipal Member me) {
        return ApiResponses.object(profiles.options(me));
    }

    @PutMapping("/profile")
    public void save(@AuthenticationPrincipal Member me, @RequestBody ProfileApiFacade.Edit input) {
        require(input.intro() != null && input.goal() != null && input.intro().length() <= 200 && input.goal().length() <= 100,
                "자기소개와 목표를 확인해 주세요.");
        validate(me, input.intro() + "\n" + input.goal());
        profiles.save(me, input);
    }

    private void validate(Member me, String body) {
        if (!body.isBlank()) require(moderation.validate(body, me) == 0, "공유할 내용을 확인해 주세요.");
    }
}

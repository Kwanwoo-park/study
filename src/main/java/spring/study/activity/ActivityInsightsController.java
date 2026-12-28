package spring.study.activity;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ActivityInsightsController {
    private final DiscoverPosts posts;
    private final ActivityQueries activity;
    private final ActivityReplay replay;
    private final PostIndex index;
    private final ActivitySignals signals;
    private final PeopleDiscovery people;
    private final SearchMemory memory;
    private final spring.study.common.cache.StudyCache cache;

    @GetMapping("/api/activity/people")
    public ResponseEntity<?> people(@AuthenticationPrincipal Member me) {
        return response(people.suggest(me));
    }

    @GetMapping("/api/activity/history")
    public ResponseEntity<?> history(@AuthenticationPrincipal Member me) {
        return response(memory.history(me,null));
    }

    @PostMapping("/api/activity/history")
    public ResponseEntity<?> history(@AuthenticationPrincipal Member me,@RequestBody SearchMemory.Change change) {
        return response(memory.history(me,change));
    }

    @GetMapping("/api/activity/days")
    public ResponseEntity<?> days(@AuthenticationPrincipal Member me) {
        return response(Map.of("month",java.time.YearMonth.from(ServiceTime.today()).toString(),"days",signals.days(me.getId())));
    }

    @GetMapping("/api/admin/redis/features")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> features() {
        return response(cache.stats());
    }

    @GetMapping("/api/activity/posts")
    public ResponseEntity<?> posts(@AuthenticationPrincipal Member me,
                                   @RequestParam(defaultValue = "HOUR") DiscoverPosts.Range range) {
        return response(posts.discover(me,range));
    }

    @GetMapping("/api/activity/me")
    public ResponseEntity<?> mine(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "false") boolean week) {
        LocalDate date = ServiceTime.today();
        LocalDate start = week ? date.with(java.time.DayOfWeek.MONDAY) : date.withDayOfMonth(1);
        return response(activity.counts(ActivityQueries.start(start),System.currentTimeMillis(),me.getId()));
    }

    @GetMapping("/api/activity/suggest")
    public ResponseEntity<?> suggest(@AuthenticationPrincipal Member me, @RequestParam String query) {
        return response(index.suggest(query,me));
    }

    @GetMapping("/api/admin/kafka/activity")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> overview() {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("summary",activity.summary(System.currentTimeMillis()));
        result.put("replay",replay.status());
        signals.estimates().ifPresent(value -> result.put("estimates",value));
        return response(result);
    }

    @PostMapping("/api/admin/kafka/activity/replay")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> restore(@AuthenticationPrincipal Member admin) {
        return ResponseEntity.status(replay.start(admin.getId()) ? 202 : 409).cacheControl(CacheControl.noStore())
                .body(replay.status());
    }

    private ResponseEntity<?> response(Object value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}

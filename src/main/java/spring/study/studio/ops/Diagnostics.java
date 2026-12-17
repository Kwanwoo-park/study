package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/studio/admin")
@RequiredArgsConstructor
public class Diagnostics {
    private final ResourceHistory history;
    private final JobMonitor jobs;
    private final TraceTimeline traces;

    @GetMapping("/traces")
    public TraceTimeline.Timeline traces(@RequestParam(required = false) java.util.UUID id) {
        return traces.find(id);
    }

    @GetMapping("/resources")
    public List<ResourcePoint> resources(@RequestParam(defaultValue = "1") int days) {
        return history.window(days);
    }

    @GetMapping("/jobs")
    public List<JobMonitor.Job> jobs() {
        return jobs.snapshot();
    }

    @PostMapping("/jobs/{name}")
    public void run(@PathVariable String name) {
        jobs.trigger(name);
    }
}

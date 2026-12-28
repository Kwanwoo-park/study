package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/studio/admin")
public class Operations {
    private final Maintenance maintenance;
    private final OpsControls controls;
    private final OpsConsole console;

    @GetMapping("/ops")
    public Map<String, Object> status() {
        return console.combined();
    }

    @GetMapping("/ops/overview")
    public OpsConsole.Overview overview() {
        return console.overview();
    }

    @GetMapping("/ops/performance")
    public OpsConsole.Performance performance() {
        return console.performance();
    }

    @GetMapping("/ops/usage")
    public OpsConsole.Usage usage() {
        return console.usage();
    }

    @PutMapping("/maintenance")
    public void schedule(@RequestBody Maintenance.Plan plan) {
        maintenance.schedule(plan);
    }

    @DeleteMapping("/maintenance")
    public void stop() {
        maintenance.schedule(null);
    }

    @PutMapping("/flags/{name}")
    public void flag(@PathVariable String name, @RequestParam boolean enabled) {
        controls.toggle(name, enabled);
    }
}

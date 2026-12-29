package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/studio/admin")
public class Operations {
    private final OperationsApiFacade operations;

    @GetMapping("/ops")
    public Map<String, Object> status() {
        return operations.combined();
    }

    @GetMapping("/ops/overview")
    public OperationsApiFacade.Overview overview() {
        return operations.overview();
    }

    @GetMapping("/ops/performance")
    public OperationsApiFacade.Performance performance() {
        return operations.performance();
    }

    @GetMapping("/ops/usage")
    public OperationsApiFacade.Usage usage() {
        return operations.usage();
    }

    @PutMapping("/maintenance")
    public void schedule(@RequestBody Maintenance.Plan plan) {
        operations.schedule(plan);
    }

    @DeleteMapping("/maintenance")
    public void stop() {
        operations.schedule(null);
    }

    @PutMapping("/flags/{name}")
    public void flag(@PathVariable String name, @RequestParam boolean enabled) {
        operations.toggle(name, enabled);
    }
}

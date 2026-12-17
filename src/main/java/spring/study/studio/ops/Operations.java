package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import spring.study.admin.component.ApiMetrics;
import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/studio/admin")
public class Operations {
    private final OpsStore store;
    private final OpsMonitor monitor;
    private final ApiMetrics metrics;
    private final OpsControls controls;

    @GetMapping("/ops")
    public Map<String,Object> status() {
        var result=new LinkedHashMap<String,Object>();
        result.put("routes",metrics.snapshot().routes());
        result.put("builds",store.list("build",15));
        result.put("sizes",store.list("size",72));
        result.put("audits",store.list("audit",100));
        result.put("audience",store.audience());
        result.put("flags",controls.flags());
        result.put("alerts",monitor.alarms());
        result.put("pool",monitor.pool());
        result.put("slow",monitor.slow());
        return result;
    }

    @PutMapping("/flags/{name}")
    public void flag(@PathVariable String name,@RequestParam boolean enabled) {
        controls.toggle(name,enabled);
    }
}

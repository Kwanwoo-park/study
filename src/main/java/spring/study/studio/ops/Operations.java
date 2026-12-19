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
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatDevices chatClients;
    private final Maintenance maintenance;

    @PutMapping("/maintenance")
    public void schedule(@RequestBody Maintenance.Plan plan) { maintenance.schedule(plan); }

    @DeleteMapping("/maintenance")
    public void stop() { maintenance.schedule(null); }
    private final OpsMonitor monitor;
    private final ApiMetrics metrics;
    private final OpsControls controls;

    @GetMapping("/ops")
    public Map<String,Object> status() {
        var result=new LinkedHashMap<String,Object>();
        result.put("search",Arrays.stream(spring.study.member.dto.SearchScope.values())
                .map(spring.study.member.dto.SearchScope::timing).filter(t->t.calls()>0).toList());
        result.put("routes",metrics.snapshot().routes());
        result.put("builds",store.list("build",15));
        result.put("sizes",store.list("size",72));
        result.put("audits",store.list("audit",100));
        result.put("audience",store.audience());
        result.put("maintenance",maintenance.current());
        if(chatClients!=null) result.put("chatClients",chatClients.summary());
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

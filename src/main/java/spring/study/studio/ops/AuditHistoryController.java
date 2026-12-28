package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/studio/admin")
public class AuditHistoryController {
    private final AuditHistory history;

    @GetMapping("/audits")
    public AuditHistory.Page audits(@RequestParam(defaultValue = "7") int days,
                                    @RequestParam(required = false) Long actor,
                                    @RequestParam(defaultValue = "all") String result,
                                    @RequestParam(defaultValue = "") String path,
                                    @RequestParam(required = false) String cursor) {
        return history.find(days, actor, result, path, cursor);
    }
}

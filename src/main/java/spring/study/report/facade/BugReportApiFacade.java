package spring.study.report.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.report.dto.BugReportItem;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.entity.BugProgress;
import spring.study.report.service.BugReportService;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class BugReportApiFacade {
    private final BugReportService reports;
    private final MemberService members;
    private final NotificationService notifications;

    @Transactional
    public void submit(Member reporter, BugReportRequest request) {
        Long id = reports.submit(reporter, request);
        String message = "새 버그 신고가 접수되었습니다. (#" + id + ")";
        for (Member admin : members.findAdministrators()) {
            notifications.createNotification(admin, message, Group.ADMIN, "/admin/report/bugs");
        }
    }

    public ResponseEntity<Map<String, Object>> page(int page, String token) {
        Page<BugReportItem> rows = reports.list(page);
        Map<Long, List<BugProgress>> history = reports.history(rows.stream().map(BugReportItem::id).toList());
        return ApiResponses.ok(Map.of("token", token, "totalPages", rows.getTotalPages(),
                "list", rows.stream().map(row -> Map.of("id", row.id(), "report", row,
                        "history", history.getOrDefault(row.id(), List.of()))).toList()));
    }
}

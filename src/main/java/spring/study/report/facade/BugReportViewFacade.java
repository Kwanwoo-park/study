package spring.study.report.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;
import spring.study.report.dto.BugReportItem;
import spring.study.report.entity.BugProgress;
import spring.study.report.service.BugReportService;

@Service
@RequiredArgsConstructor
public class BugReportViewFacade {
    private final BugReportService reports;

    public String form(Model model, Member member) {
        MemberNavigation.addTo(model, member);
        return "report/bug-form";
    }

    public String change(long id, BugProgress entry, int page) {
        reports.update(id, entry);
        return "redirect:/admin/report/bugs?page=" + Math.max(0, page) + "#bug-" + id;
    }

    public String list(int page, Model model) {
        Page<BugReportItem> results = reports.list(page);
        model.addAttribute("reports", results);
        model.addAttribute("states", BugProgress.State.values());
        model.addAttribute("history", reports.history(results.stream().map(BugReportItem::id).toList()));
        return "admin/bug-reports";
    }
}

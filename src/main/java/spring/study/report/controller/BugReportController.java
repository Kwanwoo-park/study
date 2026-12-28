package spring.study.report.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.entity.BugProgress;
import spring.study.report.facade.BugReportApiFacade;
import spring.study.report.facade.BugReportViewFacade;

@Controller
@RequiredArgsConstructor
public class BugReportController {
    private final JwtManager auth;
    private final CommonApiFacade common;
    private final BugReportApiFacade reports;
    private final BugReportViewFacade views;

    @GetMapping("/bug-report")
    public String form(Model model, HttpServletResponse response) {
        Member member = auth.getLoginMember();
        if (member == null) return "redirect:/member/login?url=/bug-report";

        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return views.form(model, member);
    }

    @PostMapping(value = "/api/bug-reports", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> submit(@Valid @RequestBody BugReportRequest report, BindingResult errors) {
        Member member = auth.requireMember();
        if (errors.hasErrors()) return common.validationFailure(errors, "신고 내용을 확인해 주세요.");

        reports.submit(member, report);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/admin/report/bugs/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public String change(@PathVariable long id, @RequestParam BugProgress.State state,
                         @RequestParam(defaultValue = "") String buildId,
                         @RequestParam(required = false) Long incidentId,
                         @RequestParam(defaultValue = "") String note,
                         @RequestParam(defaultValue = "0") int page) {
        Member admin = auth.getLoginMember();
        return views.change(id, new BugProgress(state, admin.getId(), buildId, incidentId, note), page);
    }

    @GetMapping("/admin/report/bugs")
    @PreAuthorize("hasRole('ADMIN')")
    public String list(@RequestParam(defaultValue = "0") int page, Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return views.list(page, model);
    }
}

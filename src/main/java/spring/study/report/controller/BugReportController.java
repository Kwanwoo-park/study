package spring.study.report.controller;

import jakarta.servlet.http.HttpServletRequest;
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
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.facade.BugReportFacade;

@Controller
@RequiredArgsConstructor
public class BugReportController {
    private final JwtManager auth;
    private final CommonFacade common;
    private final BugReportFacade reports;

    @GetMapping("/bug-report")
    public String form(Model model, HttpServletRequest request, HttpServletResponse response) {
        Member member = auth.getLoginMember(request);
        if (member == null) return "redirect:/member/login?url=/bug-report";

        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("email", member.getEmail());
        model.addAttribute("profile", member.getProfile());
        return "report/bug-form";
    }

    @PostMapping(value = "/api/bug-reports", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> submit(@Valid @RequestBody BugReportRequest report, BindingResult errors,
                                    HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        if (member == null) return common.unauthorized();
        if (errors.hasErrors()) return common.validationFailure(errors, "신고 내용을 확인해 주세요.");

        reports.submit(member, report);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/admin/report/bugs")
    @PreAuthorize("hasRole('ADMIN')")
    public String list(@RequestParam(defaultValue = "0") int page, Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("reports", reports.list(page));
        return "admin/bug-reports";
    }
}

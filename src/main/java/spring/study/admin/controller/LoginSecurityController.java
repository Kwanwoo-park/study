package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.admin.config.AdminSessionCheck;
import spring.study.admin.service.LoginMonitor;
import spring.study.mail.repository.SecurityMailRepository;

@Controller
@RequiredArgsConstructor
public class LoginSecurityController {
    private final LoginMonitor monitor;
    private final SecurityMailRepository mail;

    @GetMapping("/admin/login-security")
    @PreAuthorize("hasRole('ADMIN')")
    @AdminSessionCheck.Required
    public String overview(Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        var stats = monitor.snapshot();
        model.addAttribute("stats", stats);
        model.addAttribute("totals", stats.totals());
        model.addAttribute("failedMail", mail.countByDueAtIsNull());
        return "admin/login-security";
    }
}

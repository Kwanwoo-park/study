package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.admin.service.LoginMonitor;
import spring.study.mail.service.SecurityMailQueue;

@Service
@RequiredArgsConstructor
public class LoginSecurityViewFacade {
    private final LoginMonitor monitor;
    private final SecurityMailQueue notices;

    public String overview(Model model) {
        LoginMonitor.Snapshot stats = monitor.snapshot();
        model.addAttribute("stats", stats);
        model.addAttribute("totals", stats.totals());
        model.addAttribute("failedMail", notices.failedCount());
        return "admin/login-security";
    }
}

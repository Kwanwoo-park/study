package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.member.dto.MemberRequestDto;

@RequiredArgsConstructor
@Controller
@RequestMapping("/admin")
public class AdminViewController {
    private final AdminViewFacade facade;

    @GetMapping("/access-denied")
    public String accessDenied() {
        return facade.accessDenied();
    }

    @GetMapping("/administrator")
    @PreAuthorize("hasRole('ADMIN')")
    public String admin(Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("adminTab", "dashboard");
        return facade.admin();
    }

    @GetMapping("/operations")
    @PreAuthorize("hasRole('ADMIN')")
    public String operations(Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("adminTab", "operations");
        return "admin/administrator";
    }

    @GetMapping("/account/transactions")
    @PreAuthorize("hasRole('ADMIN')")
    public String accountTransactions(@RequestParam(defaultValue = "7") int days,
                                      @RequestParam(defaultValue = "") String type,
                                      @RequestParam(defaultValue = "0") int page,
                                      Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return facade.accountTransactions(model, days, type, page);
    }

    @GetMapping("/menu")
    @PreAuthorize("hasRole('ADMIN')")
    public String menu(Model model, HttpServletResponse response) {
        model.addAttribute("toolsOpen", true);
        return admin(model, response);
    }

    @GetMapping("/login-sessions")
    @PreAuthorize("hasRole('ADMIN')")
    public String loginSessions(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return "admin/login_sessions";
    }

    @GetMapping("/system/incidents")
    @PreAuthorize("hasRole('ADMIN')")
    public String systemIncidentHistory(Model model, HttpServletResponse response, @RequestParam(required = false) Long id,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "all") String status) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return id == null ? facade.systemIncidentHistory(model, page, status) : facade.incident(model, id);
    }

    @GetMapping("/memberCheck")
    public String memberCheck(Model model, @RequestParam(defaultValue = "0") Integer page,
                              @RequestParam(defaultValue = "5") Integer size) {
        return facade.memberCheck(model, page, size);
    }

    @GetMapping("/member/detail")
    public String memberDetail(Model model, MemberRequestDto requestDto) {
        return facade.memberDetail(model, requestDto);
    }

    @GetMapping("/forbidden/word/list")
    public String forbiddenWordList(Model model) {
        return facade.forbiddenWordList(model);
    }

    @GetMapping("/forbidden/word/apply")
    public String redirectToWordList() {
        return "redirect:/admin/forbidden/word/list";
    }

    @GetMapping("/report")
    public String reportList(Model model) {
        return facade.reportList(model);
    }

    @GetMapping("/report/process")
    public String reportProcessList() {
        return facade.reportProcessList();
    }

    @GetMapping("/report/history")
    public String reportHistory() {
        return facade.reportHistory();
    }

    @GetMapping("/appeal")
    public String appealList(Model model) {
        return facade.appealList(model);
    }

    @GetMapping("/files")
    public String page() {
        return facade.page();
    }

    @GetMapping("/event-logs")
    public String pageEventLog(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return "admin/event_logs";
    }

    @GetMapping("/redis")
    @PreAuthorize("hasRole('ADMIN')")
    public String pageRedis(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return "admin/redis_operations";
    }

    @GetMapping("/kafka")
    public String pageKafka(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return "admin/kafka_operations";
    }
}

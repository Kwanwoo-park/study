package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import spring.study.admin.facade.AdminViewFacade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    public String admin(HttpServletRequest request){
        return facade.admin(request);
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
    public String menu() {
        return "admin/menu";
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
    public String member_check(Model model, HttpServletRequest request, @RequestParam(required = false, defaultValue = "0") Integer page, @RequestParam(required = false, defaultValue = "5") Integer size){
        return facade.member_check(model, request, page, size);
    }

    @GetMapping("/member/detail")
    public String memberDetail(Model model, MemberRequestDto requestDto, HttpServletRequest request) {
        return facade.memberDetail(model, requestDto, request);
    }

    @GetMapping("/forbidden/word/list")
    public String forbiddenWordList(Model model, HttpServletRequest request) {
        return facade.forbiddenWordList(model, request);
    }

    @GetMapping("/forbidden/word/apply")
    public String forbiddenWordRequests(Model model, HttpServletRequest request) {
        return facade.forbiddenWordRequests(model, request);
    }

    @GetMapping("/report")
    public String reportList(Model model, HttpServletRequest request) {
        return facade.reportList(model, request);
    }

    @GetMapping("/report/process")
    public String reportProcessList(HttpServletRequest request) {
        return facade.reportProcessList(request);
    }

    @GetMapping("/report/history")
    public String reportHistory(HttpServletRequest request) {
        return facade.reportHistory(request);
    }

    @GetMapping("/appeal")
    public String appealList(Model model, HttpServletRequest request) {
        return facade.appealList(model, request);
    }

    @GetMapping("/files")
    public String page() {
        return facade.page();
    }

    @GetMapping("/github")
    public String pageGithub(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return "admin/github";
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

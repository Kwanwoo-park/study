package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.admin.config.AdminSessionCheck;
import spring.study.admin.facade.AdminRecoveryApiFacade;
import spring.study.admin.facade.AdminRecoveryViewFacade;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminRecoveryController {
    private final AdminRecoveryApiFacade recovery;
    private final AdminRecoveryViewFacade views;
    private final JwtCookieService cookies;

    @AdminSessionCheck.Required
    @GetMapping("/admin/recovery-codes")
    public String page(@AuthenticationPrincipal Member member, Model model, HttpServletResponse response, HttpServletRequest request) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return views.page(member.getId(), AdminSessionCheck.recent(request), model);
    }

    @AdminSessionCheck.Required
    @GetMapping("/api/admin/recovery-codes")
    public ResponseEntity<?> status(@AuthenticationPrincipal Member member, HttpServletRequest request) {
        return recovery.status(member.getId(), AdminSessionCheck.recent(request));
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/api/admin/recovery-codes")
    public ResponseEntity<?> issue(@AuthenticationPrincipal Member member,
            HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        return ApiResponses.object(recovery.issue(member.getId(), session));
    }

    @AdminSessionCheck.Required(recent = true)
    @DeleteMapping("/api/admin/recovery-codes")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal Member member,
            HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        recovery.revoke(member.getId(), session);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/api/admin/authenticator/setup")
    public ResponseEntity<?> setup(@AuthenticationPrincipal Member member,
            HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        return ApiResponses.object(recovery.begin(member.getId(), session));
    }

    public record Confirmation(String code) {
        @Override public String toString() { return "Confirmation[redacted]"; }
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/api/admin/authenticator")
    public ResponseEntity<Void> confirm(@AuthenticationPrincipal Member member, @RequestBody Confirmation body,
            HttpServletRequest request, HttpServletResponse response) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        recovery.confirm(member.getId(), session, body.code());
        cookies.clearAuthCookies(response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @AdminSessionCheck.Required(recent = true)
    @DeleteMapping("/api/admin/authenticator")
    public ResponseEntity<Void> disable(@AuthenticationPrincipal Member member,
            HttpServletRequest request, HttpServletResponse response) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        recovery.disable(member.getId(), session);
        cookies.clearAuthCookies(response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}

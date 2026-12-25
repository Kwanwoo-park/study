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
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.admin.service.AdminTotp;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminRecoveryController {
    private final AdminRecoveryCodes recovery;
    private final AdminTotp totp;
    private final JwtCookieService cookies;

    @AdminSessionCheck.Required
    @GetMapping("/admin/recovery-codes")
    public String page(@AuthenticationPrincipal Member member, Model model, HttpServletResponse response, HttpServletRequest request) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("recent", AdminSessionCheck.recent(request));
        model.addAttribute("totpEnabled", totp.enabled(member.getId()));
        model.addAttribute("totpConfigured", totp.configured());
        model.addAttribute("status", recovery.status(member.getId()));
        return "admin/recovery-codes";
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/api/admin/recovery-codes")
    public ResponseEntity<AdminRecoveryCodes.Batch> issue(@AuthenticationPrincipal Member member,
            HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recovery.issue(member.getId(), session));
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
    public ResponseEntity<AdminTotp.Enrollment> setup(@AuthenticationPrincipal Member member,
            HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(totp.begin(member.getId(), session));
    }

    public record Confirmation(String code) {
        @Override public String toString() { return "Confirmation[redacted]"; }
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/api/admin/authenticator")
    public ResponseEntity<Void> confirm(@AuthenticationPrincipal Member member, @RequestBody Confirmation body,
            HttpServletRequest request, HttpServletResponse response) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        totp.confirm(member.getId(), session, body.code());
        cookies.clearAuthCookies(response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @AdminSessionCheck.Required(recent = true)
    @DeleteMapping("/api/admin/authenticator")
    public ResponseEntity<Void> disable(@AuthenticationPrincipal Member member,
            HttpServletRequest request, HttpServletResponse response) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        totp.disable(member.getId(), session);
        cookies.clearAuthCookies(response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}

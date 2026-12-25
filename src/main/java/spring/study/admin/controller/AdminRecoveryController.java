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
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminRecoveryController {
    private final AdminRecoveryCodes recovery;

    @AdminSessionCheck.Required
    @GetMapping("/admin/recovery-codes")
    public String page(@AuthenticationPrincipal Member member, Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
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
}

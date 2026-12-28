package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.admin.config.AdminSessionCheck;
import spring.study.admin.facade.LoginSecurityViewFacade;

@Controller
@RequiredArgsConstructor
public class LoginSecurityController {
    private final LoginSecurityViewFacade security;

    @GetMapping("/admin/login-security")
    @PreAuthorize("hasRole('ADMIN')")
    @AdminSessionCheck.Required
    public String overview(Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return security.overview(model);
    }
}

package spring.study.jwt.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import spring.study.jwt.component.AdminLogin;

@Controller
@RequiredArgsConstructor
public class AdminLoginController {
    private final AdminLogin login;

    @GetMapping("/member/login/verify")
    public String page(@CookieValue(name = "study_admin_challenge", defaultValue = "") String challenge,
                       HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return challenge.isBlank() ? "redirect:/member/login" : "member/admin-code";
    }

    @PostMapping("/api/member/admin-login")
    public ResponseEntity<?> web(@RequestBody AdminLogin.Proof proof, HttpServletRequest request, HttpServletResponse response) {
        return login.finishWeb(proof, request, response);
    }

    @PostMapping("/api/mobile/auth/admin-login")
    public ResponseEntity<?> mobile(@RequestBody AdminLogin.Proof proof, HttpServletRequest request) {
        return login.finishMobile(proof, request);
    }
}

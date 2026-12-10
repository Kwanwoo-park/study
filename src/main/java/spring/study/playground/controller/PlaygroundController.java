package spring.study.playground.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.common.service.JwtManager;

@Controller
@RequiredArgsConstructor
public class PlaygroundController {
    private final JwtManager jwt;

    @GetMapping("/playground")
    public String rooftop(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (jwt.getLoginMember(request) == null) return "redirect:/member/login?url=/playground";
        return "playground/rooftop";
    }
}

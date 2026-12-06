package spring.study.game.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.member.entity.Member;

@Controller
public class GameViewController {
    @GetMapping("/games")
    public String games(@AuthenticationPrincipal Member member, Model model, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("memberGames", member != null);
        return "game/index";
    }
}

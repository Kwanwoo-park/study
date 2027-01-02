package spring.study.playground.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import spring.study.common.service.JwtManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Controller
@RequiredArgsConstructor
public class PlaygroundController {
    private static final Resource ALLEY = new ClassPathResource("games/alley.html");
    private static final Resource SAUNA = new ClassPathResource("games/sauna.html");
    private final JwtManager jwt;

    @GetMapping({"/alley", "/alley/"})
    public ResponseEntity<Resource> alley() throws IOException {
        return game(ALLEY, "script-src 'unsafe-inline'");
    }

    @GetMapping({"/sauna", "/sauna/"})
    public ResponseEntity<Resource> sauna() throws IOException {
        return game(SAUNA, "script-src 'unsafe-inline' 'wasm-unsafe-eval'; worker-src blob:; font-src data:; media-src data: blob:");
    }

    private ResponseEntity<Resource> game(Resource page, String runtimePolicy) throws IOException {
        // The hosted bundle checks for updates on this origin. Game assets remain inline.
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .lastModified(page.lastModified())
                .header("Content-Security-Policy", "default-src 'none'; " + runtimePolicy
                        + "; connect-src 'self'; style-src 'unsafe-inline'; img-src data: blob:;"
                        + " base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
                .body(page);
    }

    @GetMapping("/playground")
    public String rooftop(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (jwt.getLoginMember() == null) return "redirect:/member/login?url=/playground";
        return "playground/rooftop";
    }
}

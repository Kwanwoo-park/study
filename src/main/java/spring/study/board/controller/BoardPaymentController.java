package spring.study.board.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.board.dto.BoardPurchaseRequest;
import spring.study.board.facade.BoardPaymentApiFacade;
import spring.study.board.facade.BoardPaymentViewFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
public class BoardPaymentController {
    private final JwtManager jwt;
    private final BoardPaymentApiFacade payments;
    private final BoardPaymentViewFacade views;

    @GetMapping("/api/board/purchase")
    public ResponseEntity<?> options(CsrfToken token) {
        return payments.options(jwt.requireMember(), token.getToken());
    }

    @PostMapping(value = "/api/board/purchase", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> purchase(@RequestBody BoardPurchaseRequest request) {
        return payments.purchase(jwt.requireMember(), request);
    }

    @GetMapping("/board/purchases")
    public String history(Model model, @RequestParam(defaultValue = "0") int page, HttpServletResponse response) {
        Member member = jwt.getLoginMember();
        if (member == null) return "redirect:/member/login?url=/board/purchases";
        response.setHeader("Cache-Control", "no-store");
        return views.history(model, member, page);
    }
}

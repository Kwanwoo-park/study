package spring.study.payment;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.MemberNavigation;
import spring.study.common.web.ModeratedContent;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Map;

@Controller
@RequiredArgsConstructor
public class PaymentController {
    private final JwtManager jwt;
    private final SupportApiFacade support;
    private final SplitBillApiFacade splits;
    private final ModerationFacade moderation;

    @GetMapping("/account/payments")
    public String payments(Model model, HttpServletResponse response) {
        Member member = jwt.getLoginMember();
        if (member == null) return "redirect:/member/login?url=/account/payments";
        MemberNavigation.addTo(model, member);
        model.addAttribute("accountOwnerId", member.getId());
        response.setHeader("Cache-Control", "no-store");
        return "account/payments";
    }

    private ResponseEntity<?> page(List<?> items) {
        return ApiResponses.ok(Map.of("items", items.subList(0, Math.min(items.size(), 20)), "more", items.size() > 20));
    }

    @GetMapping("/api/payments/options")
    public ResponseEntity<?> options(CsrfToken token) {
        return ApiResponses.object(support.options(jwt.requireMember(), token.getToken()));
    }

    public record Settings(boolean enabled, String account) {}

    @PostMapping(value = "/api/payments/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> configure(@RequestBody Settings request) {
        if (request.enabled() && (request.account() == null || request.account().isBlank()))
            throw new IllegalArgumentException("후원받을 계좌를 선택해 주세요.");
        support.configure(jwt.requireMember(), request.enabled() ? request.account() : null);
        return ApiResponses.ok(Map.of("enabled", request.enabled()));
    }

    @GetMapping("/api/payments/author")
    public ResponseEntity<?> author(@RequestParam long id, @RequestParam(required = false) Long board) {
        return ApiResponses.object(support.author(jwt.requireMember(), id, board));
    }

    @PostMapping(value = "/api/payments/support", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> send(@RequestBody SupportApiFacade.Request request, HttpServletResponse response) {
        Member member = jwt.requireMember();
        if (request.message() != null && !request.message().isBlank()) {
            ResponseEntity<?> rejection = ModeratedContent.CHAT.rejectionFor(
                    moderation.validate(request.message(), member, response));
            if (rejection != null) return rejection;
        }
        return ApiResponses.object(support.send(member, request));
    }

    @GetMapping("/api/payments/support")
    public ResponseEntity<?> supportHistory(@RequestParam boolean received, @RequestParam(defaultValue = "0") int page) {
        return page(support.history(jwt.requireMember(), received, page));
    }

    @GetMapping("/api/payments/room")
    public ResponseEntity<?> room(@RequestParam String room, @RequestParam(required = false) Long meeting) {
        return ApiResponses.object(splits.room(jwt.requireMember(), room, meeting));
    }

    @PostMapping(value = "/api/payments/splits", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> create(@RequestBody SplitBillApiFacade.Create request, HttpServletResponse response) {
        Member member = jwt.requireMember();
        ResponseEntity<?> rejection = ModeratedContent.CHAT.rejectionFor(moderation.validate(request.title(), member, response));
        if (rejection != null) return rejection;
        return ApiResponses.ok(Map.of("id", splits.create(member, request)));
    }

    @GetMapping("/api/payments/splits")
    public ResponseEntity<?> bills(@RequestParam(required = false) String room, @RequestParam(defaultValue = "0") int page) {
        return page(splits.list(jwt.requireMember(), room, page));
    }

    @GetMapping("/api/payments/splits/{id}")
    public ResponseEntity<?> bill(@PathVariable long id) {
        return ApiResponses.object(splits.detail(jwt.requireMember(), id));
    }

    @PostMapping(value = "/api/payments/pay", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> pay(@RequestBody SplitBillApiFacade.Pay request) {
        return ApiResponses.object(splits.pay(jwt.requireMember(), request));
    }

    @PostMapping("/api/payments/splits/{id}/remind")
    public ResponseEntity<?> remind(@PathVariable long id) {
        return ApiResponses.ok(Map.of("count", splits.remind(jwt.requireMember(), id)));
    }

    @PostMapping("/api/payments/splits/{id}/close")
    public ResponseEntity<?> close(@PathVariable long id) {
        splits.close(jwt.requireMember(), id);
        return ApiResponses.ok(Map.of("closed", true));
    }
}

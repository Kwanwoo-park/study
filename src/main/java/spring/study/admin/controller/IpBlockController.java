package spring.study.admin.controller;

import spring.study.admin.config.AdminSessionCheck;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.admin.facade.IpBlockViewFacade;
import spring.study.member.entity.Member;

@Controller
@RequestMapping("/admin/ip-blocks")
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class IpBlockController {
    private final IpBlockViewFacade facade;

    @GetMapping
    public String list(Model model, HttpServletRequest request, HttpServletResponse response) {
        if (request.getUserPrincipal() instanceof org.springframework.security.core.Authentication auth
                && auth.getPrincipal() instanceof Member viewer)
            log.info("Admin privacy access action=connection-and-block-list adminId={}", viewer.getId());
        model.addAttribute("connection", facade.connection(request));
        return facade.list(model, response);
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping
    public String block(@RequestParam String ipAddress, @AuthenticationPrincipal Member admin,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        return facade.block(ipAddress, admin, request, response, model);
    }

    @AdminSessionCheck.Required(recent = true)
    @PostMapping("/email")
    public String blockEmail(@RequestParam String email, @AuthenticationPrincipal Member admin,
                             HttpServletResponse response, Model model) {
        return facade.blockEmail(email, admin, response, model);
    }
}

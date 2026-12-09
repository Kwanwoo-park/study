package spring.study.jwt.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.facade.DeviceSessionFacade;
import spring.study.member.entity.Member;

import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class DeviceSessionController {
    private final JwtManager auth;
    private final CommonFacade common;
    private final DeviceSessionFacade devices;

    @GetMapping("/member/devices")
    public String page(HttpServletRequest request) {
        return auth.getLoginMember(request) == null ? "redirect:/member/login?url=/member/devices" : "member/devices";
    }

    @GetMapping("/api/member/devices")
    @ResponseBody
    public ResponseEntity<?> list(HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized()
                : devices.list(member, (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID));
    }

    @DeleteMapping("/api/member/devices/{id}")
    @ResponseBody
    public ResponseEntity<?> revoke(@PathVariable UUID id, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : devices.revoke(member, id);
    }
}

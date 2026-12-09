package spring.study.notification.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.notification.facade.MobilePushFacade;

import java.util.UUID;

@RestController
@RequestMapping("/api/mobile/push")
@RequiredArgsConstructor
public class MobilePushController {
    private final JwtManager auth;
    private final CommonFacade common;
    private final MobilePushFacade push;

    @GetMapping("/preview")
    public ResponseEntity<?> preview(HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.preview(member, null);
    }

    @PutMapping("/preview")
    public ResponseEntity<?> preview(@RequestBody MobilePushFacade.Preference preference, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.preview(member, preference.enabled());
    }

    @GetMapping("/rooms/{id}/mute")
    public ResponseEntity<?> mute(@PathVariable String id, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.mute(member, id, null);
    }

    @PutMapping("/rooms/{id}/mute")
    public ResponseEntity<?> mute(@PathVariable String id, @RequestBody MobilePushFacade.Preference preference,
                                  HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.mute(member, id, preference.enabled());
    }

    @PutMapping("/devices/{id}")
    public ResponseEntity<?> register(@PathVariable UUID id, @RequestBody MobilePushFacade.Device body,
                                      HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        if (member == null) return common.unauthorized();
        return push.register(id, member, body, (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID));
    }

    @DeleteMapping("/devices/{id}")
    public ResponseEntity<?> unregister(@PathVariable UUID id, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.unregister(id, member);
    }

    @GetMapping("/notifications/{id}")
    public ResponseEntity<?> open(@PathVariable Long id, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : push.open(id, member);
    }
}

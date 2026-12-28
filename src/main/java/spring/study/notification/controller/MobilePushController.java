package spring.study.notification.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;
import spring.study.notification.facade.MobilePushApiFacade;

import java.util.UUID;

@RestController
@RequestMapping("/api/mobile/push")
@RequiredArgsConstructor
public class MobilePushController {
    private final JwtManager auth;
    private final MobilePushApiFacade push;

    @GetMapping("/preview")
    public ResponseEntity<?> preview() {
        Member member = auth.requireMember();
        return push.preview(member, null);
    }

    @PutMapping("/preview")
    public ResponseEntity<?> preview(@RequestBody MobilePushApiFacade.Preference preference) {
        Member member = auth.requireMember();
        return push.preview(member, preference.enabled());
    }

    @GetMapping("/rooms/{id}/mute")
    public ResponseEntity<?> mute(@PathVariable String id) {
        Member member = auth.requireMember();
        return push.mute(member, id, null);
    }

    @PutMapping("/rooms/{id}/mute")
    public ResponseEntity<?> mute(@PathVariable String id, @RequestBody MobilePushApiFacade.Preference preference) {
        Member member = auth.requireMember();
        return push.mute(member, id, preference.enabled());
    }

    @PutMapping("/devices/{id}")
    public ResponseEntity<?> register(@PathVariable UUID id, @RequestBody MobilePushApiFacade.Device body,
                                      HttpServletRequest request) {
        Member member = auth.requireMember();
        return push.register(id, member, body, (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID));
    }

    @DeleteMapping("/devices/{id}")
    public ResponseEntity<?> unregister(@PathVariable UUID id) {
        Member member = auth.requireMember();
        return push.unregister(id, member);
    }

    @GetMapping("/notifications/{id}")
    public ResponseEntity<?> open(@PathVariable Long id) {
        Member member = auth.requireMember();
        return push.open(id, member);
    }
}

package spring.study.jwt.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.component.ClientIpResolver;
import spring.study.common.service.JwtManager;
import spring.study.jwt.dto.MobileAuthRequest;
import spring.study.jwt.dto.MobileOAuthExchangeRequest;
import spring.study.jwt.facade.MobileAuthApiFacade;
import spring.study.member.dto.MemberRequestDto;

@RestController
@RequestMapping("/api/mobile/auth")
@RequiredArgsConstructor
public class MobileAuthController {
    private final MobileAuthApiFacade mobileAuthApiFacade;
    private final JwtManager jwtManager;

    @GetMapping("/me")
    public ResponseEntity<?> me() {
        return mobileAuthApiFacade.me(jwtManager.getLoginMember());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody MemberRequestDto request, HttpServletRequest servletRequest) {
        return mobileAuthApiFacade.login(request, ClientIpResolver.resolve(servletRequest));
    }

    @GetMapping("/oauth/{provider}")
    public ResponseEntity<?> startOAuth(@PathVariable String provider, HttpServletResponse response) {
        return mobileAuthApiFacade.startOAuth(provider, response);
    }

    @PostMapping("/oauth/exchange")
    public ResponseEntity<?> exchange(@RequestBody MobileOAuthExchangeRequest request, HttpServletRequest servletRequest) {
        return mobileAuthApiFacade.exchange(request, ClientIpResolver.resolve(servletRequest));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody MobileAuthRequest request, HttpServletRequest servletRequest) {
        return mobileAuthApiFacade.refresh(request, ClientIpResolver.resolve(servletRequest));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestBody MobileAuthRequest request) {
        return mobileAuthApiFacade.logout(request);
    }
}

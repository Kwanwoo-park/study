package spring.study.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.common.component.ClientIpResolver;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.dto.PasswordVerificationRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.facade.MemberApiFacade;
import spring.study.member.facade.MemberWithdrawalApiFacade;
import spring.study.member.facade.RegistrationEmailViewFacade;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/member")
public class MemberApiController {
    private final JwtManager jwtManager;
    private final CommonApiFacade commonFacade;
    private final MemberApiFacade memberFacade;
    private final MemberWithdrawalApiFacade withdrawal;

    @PatchMapping("/login")
    public ResponseEntity<?> loginAction(
            @RequestBody MemberRequestDto dto,
            HttpServletRequest request,
            HttpServletResponse response) {
        return memberFacade.login(dto, request, response, ClientIpResolver.resolve(request));
    }

    @GetMapping("/csrf")
    public ResponseEntity<?> csrf(org.springframework.security.web.csrf.CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(java.util.Map.of("token", csrf.getToken()));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logoutAction(HttpServletRequest request, HttpServletResponse response) {
        return memberFacade.logout(jwtManager.getLoginMember(), request, response);
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerAction(@RequestBody @Valid MemberRequestDto memberRequestDto,
                                            HttpServletRequest request) {
        return memberFacade.register(memberRequestDto, RegistrationEmailViewFacade.currentAttempt(request));
    }

    @GetMapping("/duplicateCheck")
    public ResponseEntity<?> duplicateCheck(@RequestParam String email) {
        return memberFacade.duplicateCheck(email);
    }

    @PatchMapping("/detail/action")
    public ResponseEntity<?> detailAction(@RequestPart MultipartFile file) {
        Member member = jwtManager.requireMember();
        return memberFacade.changeProfileImage(file, member);
    }

    @GetMapping("/find/email")
    public ResponseEntity<?> findAction(@RequestParam String email) {
        Member member = jwtManager.requireMember();
        if (!member.getEmail().equals(email)) return commonFacade.wrongAccess();
        return memberFacade.findEmail(email);
    }

    @GetMapping("/find/info")
    public ResponseEntity<?> findAction(@RequestParam String birth, @RequestParam String phone) {
        return memberFacade.findInfo(birth, phone);
    }

    @PatchMapping("/updatePassword")
    public ResponseEntity<?> updatePasswordAction(@RequestBody MemberRequestDto memberUpdateDto) {
        return memberFacade.recoverPassword(memberUpdateDto, jwtManager.getLoginMember());
    }

    @PostMapping("/password-verification/send")
    public ResponseEntity<?> sendPasswordCode(HttpServletRequest request) {
        Member member = jwtManager.requireMember();
        return memberFacade.sendPasswordCode(member, request);
    }

    @PostMapping("/password-verification/verify")
    public ResponseEntity<?> verifyPasswordChange(
            @Valid @RequestBody PasswordVerificationRequestDto verificationRequest,
            BindingResult bindingResult, HttpServletRequest request
    ) {
        Member member = jwtManager.requireMember();
        if (bindingResult.hasErrors()) return commonFacade.validationFailure(bindingResult, "인증번호를 확인해주세요");

        return memberFacade.verifyPasswordChange(verificationRequest.getCode(), member, request);
    }

    @PatchMapping("/updatePassword/authenticated")
    public ResponseEntity<?> changeOwnPassword(
            @RequestBody MemberRequestDto memberUpdateDto,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        Member member = jwtManager.requireMember();
        return memberFacade.changeOwnPassword(memberUpdateDto.getPassword(), member, request, response);
    }

    @PatchMapping("/updatePhone")
    public ResponseEntity<?> updatePhone(@RequestBody @Valid MemberRequestDto memberUpdateDto) {
        return memberFacade.updatePhone(memberUpdateDto, jwtManager.requireMember());
    }

    @PatchMapping("/visibility")
    public ResponseEntity<?> updateVisibility(@RequestBody MemberRequestDto memberUpdateDto) {
        Member member = jwtManager.requireMember();
        return memberFacade.updateVisibility(memberUpdateDto.getVisibility(), member);
    }

    @GetMapping("/search")
    public ResponseEntity<?> searchMember(@RequestParam String name, @RequestParam(required = false) Long beforeId) {
        Member member = jwtManager.requireMember();
        return memberFacade.search(name, member, beforeId);
    }

    @DeleteMapping("/withdrawal")
    public ResponseEntity<?> withdrawalAction(HttpServletRequest request, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        return withdrawal.withdraw(member, request, response);
    }
}

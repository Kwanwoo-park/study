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
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.dto.PasswordVerificationRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.facade.MemberFacade;
import spring.study.member.facade.MemberWithdrawalFacade;
import spring.study.member.facade.RegistrationEmailFacade;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/member")
public class MemberApiController {
    private final JwtManager jwtManager;
    private final CommonFacade commonFacade;
    private final MemberFacade memberFacade;
    private final MemberWithdrawalFacade withdrawal;

    @PatchMapping("/login")
    public ResponseEntity<?> loginAction(@RequestBody MemberRequestDto dto, HttpServletRequest request, HttpServletResponse response) {
        return memberFacade.login(dto, request, response, ClientIpResolver.resolve(request));
    }

    @GetMapping("/logout")
    public ResponseEntity<?> logoutAction(HttpServletRequest request, HttpServletResponse response) {
        return memberFacade.logout(jwtManager.getLoginMember(request), request, response);
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerAction(@RequestBody @Valid MemberRequestDto memberRequestDto,
                                            HttpServletRequest request) {
        return memberFacade.register(memberRequestDto, RegistrationEmailFacade.currentAttempt(request));
    }

    @GetMapping("/duplicateCheck")
    public ResponseEntity<?> duplicateCheck(@RequestParam() String email) {
        return memberFacade.duplicateCheck(email);
    }

    @PatchMapping("/detail/action")
    public ResponseEntity<?> detailAction(@RequestPart MultipartFile file, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return memberFacade.changeProfileImage(file, member);
    }

    @GetMapping("/find/email")
    public ResponseEntity<?> findAction(@RequestParam String email, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (!member.getEmail().equals(email)) return commonFacade.wrongAccess();
        return memberFacade.findEmail(email);
    }

    @GetMapping("/find/info")
    public ResponseEntity<?> findAction(@RequestParam String birth, @RequestParam String phone) {
        return memberFacade.findInfo(birth, phone);
    }

    @PatchMapping("/updatePassword")
    public ResponseEntity<?> updatePasswordAction(@RequestBody MemberRequestDto memberUpdateDto, HttpServletRequest request, HttpServletResponse response) {
        return memberFacade.recoverPassword(memberUpdateDto, jwtManager.getLoginMember(request));
    }

    @PostMapping("/password-verification/send")
    public ResponseEntity<?> sendPasswordCode(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return memberFacade.sendPasswordCode(member);
    }

    @PostMapping("/password-verification/verify")
    public ResponseEntity<?> verifyPasswordChange(
            @Valid @RequestBody PasswordVerificationRequestDto verificationRequest,
            BindingResult bindingResult,
            HttpServletRequest request
    ) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (bindingResult.hasErrors()) return commonFacade.validationFailure(bindingResult, "인증번호를 확인해주세요");

        return memberFacade.verifyPasswordChange(verificationRequest.getCode(), member);
    }

    @PatchMapping("/updatePassword/authenticated")
    public ResponseEntity<?> changeOwnPassword(
            @RequestBody MemberRequestDto memberUpdateDto,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return memberFacade.changeOwnPassword(memberUpdateDto.getPassword(), member, request, response);
    }

    @PatchMapping("/updatePhone")
    public ResponseEntity<?> updatePhone(@RequestBody @Valid MemberRequestDto memberUpdateDto, HttpServletRequest request) {
        return memberFacade.updatePhone(memberUpdateDto);
    }

    @PatchMapping("/visibility")
    public ResponseEntity<?> updateVisibility(@RequestBody MemberRequestDto memberUpdateDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return memberFacade.updateVisibility(memberUpdateDto.getVisibility(), member);
    }

    @GetMapping("/search")
    public ResponseEntity<?> searchMember(@RequestParam() String name, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return memberFacade.search(name, member);
    }

    @DeleteMapping("/withdrawal")
    public ResponseEntity<?> withdrawalAction(HttpServletRequest request, HttpServletResponse response) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return withdrawal.withdraw(member, request, response);
    }
}

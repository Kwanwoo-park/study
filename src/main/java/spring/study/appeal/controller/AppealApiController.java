package spring.study.appeal.controller;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import spring.study.appeal.dto.AppealRequestDto;
import spring.study.appeal.dto.AppealVerificationConfirmRequest;
import spring.study.appeal.dto.AppealVerificationSendRequest;
import spring.study.appeal.facade.AppealApiFacade;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/appeal")
public class AppealApiController {
    private final AppealApiFacade appealApiFacade;
    private final JwtManager jwtManager;
    private final CommonApiFacade commonApiFacade;

    @GetMapping("/context")
    public ResponseEntity<?> context() {
        Member member = jwtManager.requireMember();
        return appealApiFacade.context(member);
    }

    @PostMapping("/verification/send")
    public ResponseEntity<?> sendVerificationCode(@Valid @RequestBody AppealVerificationSendRequest verificationRequest,
                                                  BindingResult bindingResult, HttpSession session) {
        if (bindingResult.hasErrors())
            return commonApiFacade.validationFailure(bindingResult, "이메일을 확인해주세요");

        return appealApiFacade.sendVerificationCode(verificationRequest.email(), session.getId());
    }

    @PostMapping("/verification/verify")
    public ResponseEntity<?> verifyEmail(@Valid @RequestBody AppealVerificationConfirmRequest verificationRequest,
                                         BindingResult bindingResult, HttpSession session) {
        if (bindingResult.hasErrors())
            return commonApiFacade.validationFailure(bindingResult, "인증번호를 확인해주세요");

        return appealApiFacade.verifyEmail(verificationRequest, session.getId());
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody AppealRequestDto requestDto, BindingResult bindingResult) {
        if (bindingResult.hasErrors())
            return commonApiFacade.validationFailure(bindingResult, "상소문 입력 내용을 확인해주세요");

        return appealApiFacade.create(requestDto, jwtManager.getLoginMember());
    }
}

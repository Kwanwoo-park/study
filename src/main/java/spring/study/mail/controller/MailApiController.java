package spring.study.mail.controller;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.member.dto.MemberRequestDto;
import spring.study.mail.facade.MailApiFacade;

import java.util.Map;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/mail")
public class MailApiController {
    private final MailApiFacade mailFacade;

    @PostMapping("/confirm")
    public ResponseEntity<Map<String, Object>> mailConfirm(@RequestBody MemberRequestDto memberRequestDto, HttpSession session) {
        return mailFacade.confirm(memberRequestDto.getEmail(), session.getId());
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestBody MemberRequestDto request, HttpSession session) {
        return mailFacade.verify(request.getEmail(), request.getCode(), session.getId());
    }
}

package spring.study.jwt.facade;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import spring.study.jwt.component.LoginSessions;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

@Service
@RequiredArgsConstructor
public class JwtAuthenticationFacade {
    private final MemberService memberService;
    private final LoginSessions sessions;

    public void login(Member member, HttpServletRequest request, HttpServletResponse response, String ipAddress) {
        Member updated = memberService.updateLastLoginTime(member.getId());
        sessions.startWeb(updated, request, response, ipAddress);
    }

    public void logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.endWeb(request, response);
    }
}

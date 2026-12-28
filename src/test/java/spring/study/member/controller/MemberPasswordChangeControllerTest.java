package spring.study.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.LoginSessions;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.facade.MemberApiFacade;
import spring.study.member.facade.MemberWithdrawalApiFacade;
import spring.study.member.service.MemberService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberPasswordChangeControllerTest {
    @Mock private JwtManager jwtManager;
    @Mock private CommonApiFacade commonApiFacade;
    @Mock private RequestRateLimiter limits;
    @Spy @InjectMocks private MemberApiFacade memberApiFacade;
    @Mock private MemberService memberService;
    @Mock private LoginSessions sessions;
    @Mock private EmailVerificationService emailVerification;
    @Mock private spring.study.member.component.CompromisedPasswords compromisedPasswords;
    private final HttpServletRequest httpRequest = mock(HttpServletRequest.class);
    private final HttpServletResponse httpResponse = mock(HttpServletResponse.class);
    private MemberApiController controller;
    private Member member;

    @BeforeEach
    void setUp() {
        controller = new MemberApiController(
                jwtManager,
                commonApiFacade,
                memberApiFacade,
                mock(MemberWithdrawalApiFacade.class)
        );
        member = Member.builder().id(7L).email("member@example.com").build();
    }

    @Test
    void passwordChangeNeedsUnusedEmailProof() {
        MemberRequestDto request = MemberRequestDto.builder().password("a new test password").build();
        when(jwtManager.requireMember()).thenReturn(member);
        when(httpRequest.getAttribute(spring.study.jwt.component.JwtAuthenticationFilter.SESSION_ID)).thenReturn("session");
        when(emailVerification.consumePasswordChange("7", member.getEmail(), "session")).thenReturn(false);

        ResponseEntity<?> response = controller.changeOwnPassword(request, httpRequest, httpResponse);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(memberApiFacade, never()).updatePassword("a new test password", member);
        verify(sessions, never()).endWeb(httpRequest, httpResponse);
    }

    @Test
    void recoveryChecksProofBeforeAccountLookup() {
        MemberRequestDto request = MemberRequestDto.builder().email("member@example.com").password("a new test password").build();
        request.setVerificationToken("invalid-proof");
        ResponseEntity<?> response = controller.updatePasswordAction(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(emailVerification).consume(EmailVerificationPurpose.EMAIL, member.getEmail(), member.getEmail(), "invalid-proof");
        verifyNoInteractions(memberService);
    }

}

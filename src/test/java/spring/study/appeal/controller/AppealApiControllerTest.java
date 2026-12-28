package spring.study.appeal.controller;

import spring.study.common.component.RequestRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.appeal.entity.Appeal;
import spring.study.appeal.entity.AppealStatus;
import spring.study.appeal.dto.AppealResponseDto;
import spring.study.appeal.facade.AppealApiFacade;
import spring.study.appeal.service.AppealService;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.sanction.service.MemberSanctionService;

import java.util.List;
import java.time.Duration;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AppealApiControllerTest {
    private final JwtManager jwtManager = spy(JwtManager.class);
    private final AppealService service = mock(AppealService.class);
    private final EmailVerificationService verificationService = mock(EmailVerificationService.class);
    private final spring.study.member.service.MemberService memberService = mock(spring.study.member.service.MemberService.class);
    private final MemberSanctionService sanctions = mock(MemberSanctionService.class);
    private final Member member = Member.builder().id(7L).email("appeal@example.test").build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AppealApiController(
                new AppealApiFacade(mock(RequestRateLimiter.class), service, verificationService, memberService, sanctions,
                        mock(spring.study.notification.service.NotificationService.class),
                        new spring.study.common.component.TransactionRunner(mock(org.springframework.transaction.PlatformTransactionManager.class))),
                jwtManager, new CommonApiFacade())).build();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void blockedGuestCanVerifyAndSubmit(boolean permanent) throws Exception {
        if (permanent) member.ban();
        else member.suspendUntil(LocalDateTime.now().plusDays(1));
        when(memberService.findMemberOrNull(member.getEmail())).thenReturn(member);
        when(memberService.lockMemberByEmail(member.getEmail())).thenReturn(member);
        when(verificationService.verify(eq(EmailVerificationPurpose.APPEAL), eq("7"), eq(member.getEmail()), eq("123456"), anyString()))
                .thenReturn("proof");
        when(verificationService.consume(EmailVerificationPurpose.APPEAL, "7", member.getEmail(), "proof")).thenReturn(true);
        when(service.create(any(), eq(member), isNull())).thenReturn(Appeal.builder()
                .id(19L).member(member).title("상소").content("상소 내용").build());

        Appeal previous = Appeal.builder().id(12L).member(member).title("이전 상소").content("기존 본문")
                .status(AppealStatus.REJECTED).build();
        when(service.findByMember(member)).thenReturn(List.of(new AppealResponseDto(previous)));
        sendCode().andExpect(status().isOk()).andExpect(jsonPath("appeals").doesNotExist());
        verify(verificationService).send(eq(EmailVerificationPurpose.APPEAL), eq("7"), eq(member.getEmail()), anyString());
        verifyCode().andExpect(status().isOk()).andExpect(jsonPath("verificationToken").value("proof"))
                .andExpect(jsonPath("appeals[0].status").value("REJECTED"))
                .andExpect(jsonPath("appeals[0].content").value("기존 본문"));
        submit()
                .andExpect(status().isOk()).andExpect(jsonPath("result").value(19))
                .andExpect(jsonPath("appeal.memberEmail").value(member.getEmail()));
        verify(verificationService).consume(EmailVerificationPurpose.APPEAL, "7", member.getEmail(), "proof");
        verify(service).create(argThat(dto -> "proof".equals(dto.getVerificationToken())), eq(member), isNull());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void warningsAndExpiredBansPreventGuestAppeals(boolean expiredSuspension) throws Exception {
        if (expiredSuspension) member.suspendUntil(LocalDateTime.now().minusDays(1));
        else member.addWarning();
        when(memberService.findMemberOrNull(member.getEmail())).thenReturn(member);
        when(memberService.lockMemberByEmail(member.getEmail())).thenReturn(member);

        sendCode().andExpect(status().isOk())
                .andExpect(jsonPath("expiresInSeconds").value(Duration.ofMinutes(5).toSeconds()));
        verifyCode().andExpect(status().isBadRequest()).andExpect(jsonPath("verificationToken").doesNotExist());
        submit().andExpect(status().isForbidden());
        verifyNoInteractions(verificationService, service);
    }

    @Test
    void blockedEmailNeedsProofForAppealHistory() throws Exception {
        member.ban();
        when(memberService.findMemberOrNull(member.getEmail())).thenReturn(member);
        when(verificationService.verify(eq(EmailVerificationPurpose.APPEAL), eq("7"), eq(member.getEmail()), anyString(), anyString()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST));

        verifyCode().andExpect(status().isBadRequest()).andExpect(jsonPath("appeals").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test
    void unblockingPreventsVerifiedGuestAppeal() throws Exception {
        member.ban();
        when(memberService.findMemberOrNull(member.getEmail())).thenReturn(member);
        when(memberService.lockMemberByEmail(member.getEmail())).thenReturn(member);
        when(verificationService.verify(eq(EmailVerificationPurpose.APPEAL), eq("7"), eq(member.getEmail()), eq("123456"), anyString()))
                .thenReturn("proof");
        verifyCode().andExpect(status().isOk()).andExpect(jsonPath("verificationToken").value("proof"));

        member.activate();
        submit().andExpect(status().isForbidden());
        verify(verificationService, never()).consume(any(), anyString(), anyString(), anyString());
        verify(service).findByMember(member);
        verifyNoMoreInteractions(service);
    }

    @Test
    void signedInMemberCanReadHistoryButCannotSubmit() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(member);

        mvc.perform(get("/api/appeal/context")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.result").value(10)).andExpect(jsonPath("$.appeals").isArray());
        submit().andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.result").value(-10));
        verify(service, never()).create(any(), any(), any());
    }

    private ResultActions sendCode() throws Exception {
        return mvc.perform(post("/api/appeal/verification/send").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"appeal@example.test"}
                """));
    }

    private ResultActions verifyCode() throws Exception {
        return mvc.perform(post("/api/appeal/verification/verify").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"appeal@example.test","code":"123456"}
                """));
    }

    private ResultActions submit() throws Exception {
        return mvc.perform(post("/api/appeal").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"appeal@example.test","verificationToken":"proof","title":"상소","content":"상소 내용"}
                """));
    }
}

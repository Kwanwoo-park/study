package spring.study.common.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.ExtendedModelMap;
import spring.study.account.controller.AccountApiController;
import spring.study.account.facade.AccountApiFacade;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MemberSessionTest {
    private final JwtManager session = new JwtManager();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anonymousAndBlockedMembersGetTheSameApiErrorBeforeAnyAccountLookup() throws Exception {
        AccountApiFacade accounts = mock(AccountApiFacade.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AccountApiController(session, accounts))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(get("/api/account/list")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(-10))
                .andExpect(jsonPath("$.message").value("유효하지 않은 세션"));

        signIn(Role.DENIED);
        mvc.perform(get("/api/account/list")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(-10))
                .andExpect(jsonPath("$.message").value("유효하지 않은 세션"));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(accounts);
    }

    @Test
    void adminPagesPreserveReturnPathsAndClearUnauthorizedMemberSessions() {
        MemberService members = mock(MemberService.class);
        AdminViewFacade admin = new AdminViewFacade(members, session, null, null, null, null, null);
        ExtendedModelMap model = new ExtendedModelMap();
        assertThat(admin.memberCheck(model, 0, 5))
                .isEqualTo("redirect:/member/login?error=true&exception=Not Found&url=/admin/memberCheck");
        signIn(Role.USER);
        assertThat(admin.memberCheck(model, 0, 5)).isEqualTo("redirect:/member/login?error=true&exception=Wrong Accept");
        assertThat(session.getLoginMember()).isNull();
        verifyNoInteractions(members);
    }

    private void signIn(Role role) {
        Member member = Member.builder().id(7L).role(role).build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(member, null, List.of()));
    }
}

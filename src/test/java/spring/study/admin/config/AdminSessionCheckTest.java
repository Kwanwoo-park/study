package spring.study.admin.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.HandlerMethod;
import spring.study.admin.controller.AdminApiController;
import spring.study.admin.controller.AdminFileController;
import spring.study.admin.controller.AdminRecoveryController;
import spring.study.admin.controller.IpBlockController;
import spring.study.admin.facade.AdminApiFacade;
import spring.study.admin.facade.AdminFileApiFacade;
import spring.study.admin.facade.IpBlockViewFacade;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberWithdrawalApiFacade;
import spring.study.report.entity.ReportAction;
import spring.study.report.facade.ReportApiFacade;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminSessionCheckTest {
    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request, long age) {
        return request.requestAttr(JwtAuthenticationFilter.class.getName() + ".verifiedRole", Role.ADMIN)
                .requestAttr(JwtAuthenticationFilter.ADMIN_VERIFIED_AT, Instant.now().minusSeconds(age));
    }

    @Test
    void staleProofStopsBlockingWithdrawalAndDownloadsBeforeTheServiceRuns() throws Exception {
        AdminApiFacade members = mock(AdminApiFacade.class);
        MemberWithdrawalApiFacade withdrawal = mock(MemberWithdrawalApiFacade.class);
        AdminFileApiFacade files = mock(AdminFileApiFacade.class);
        IpBlockViewFacade blocks = mock(IpBlockViewFacade.class);
        JwtManager auth = mock(JwtManager.class);
        when(auth.requireMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new AdminApiController(auth, null, members, null, null, null, withdrawal, null, null, null),
                new AdminFileController(files), new IpBlockController(blocks))
                .addInterceptors(new AdminSessionCheck()).build();

        for (MockHttpServletRequestBuilder request : List.of(patch("/api/admin/member/deny"), delete("/api/admin/member/withdrawal"),
                get("/api/admin/files/test/download"), post("/admin/ip-blocks"), post("/admin/ip-blocks/email"))) {
            mvc.perform(admin(request, 601)).andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value("ADMIN_RELOGIN_REQUIRED"));
        }
        mvc.perform(admin(get("/api/admin/files/test/download"), 601).header("Sec-Fetch-Mode", "navigate"))
                .andExpect(status().isForbidden()).andExpect(content().contentTypeCompatibleWith("text/plain"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("다시 로그인")));
        mvc.perform(get("/api/admin/files/test/download")).andExpect(status().isForbidden());
        verifyNoInteractions(members, withdrawal, files, blocks);

        mvc.perform(admin(patch("/api/admin/member/deny"), 30).contentType("application/json").content("{\"id\":7}"))
                .andExpect(status().isOk());
        verify(members).memberDeny(argThat(member -> member.getId().equals(7L)));
        mvc.perform(admin(get("/api/admin/files/test/download"), 30)).andExpect(status().isOk());
        verify(files).download("test");
    }

    @Test
    void reportDecisionsRequireRecentLoginOnlyForSuspensionOrBan() throws Exception {
        JwtManager auth = mock(JwtManager.class);
        Member reviewer = Member.builder().role(Role.ADMIN).build();
        when(auth.requireMember()).thenReturn(reviewer);
        ReportApiFacade reports = mock(ReportApiFacade.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new AdminApiController(auth, null, null, null, null, null, null, null, reports, null))
                .addInterceptors(new AdminSessionCheck()).build();
        for (ReportAction action : List.of(ReportAction.PERMANENT_BAN, ReportAction.TEMPORARY_SUSPEND)) {
            mvc.perform(admin(report(action), 601)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ADMIN_RELOGIN_REQUIRED"));
        }
        verifyNoInteractions(reports);
        mvc.perform(admin(report(ReportAction.WARNING), 601)).andExpect(status().isOk());
        mvc.perform(admin(report(ReportAction.PERMANENT_BAN), 30)).andExpect(status().isOk());
        verify(reports, times(2)).process(eq(1L), any(), same(reviewer));
    }

    private MockHttpServletRequestBuilder report(ReportAction action) {
        return patch("/api/admin/report/1").contentType("application/json")
                .content("{\"status\":\"RESOLVED\",\"action\":\"" + action + "\"}");
    }

    @Test
    void recentProofNeededForAllRecoveryChangesButNotTheOverview() throws Exception {
        AdminSessionCheck check = new AdminSessionCheck();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthenticationFilter.class.getName() + ".verifiedRole", Role.ADMIN);
        AdminRecoveryController controller = mock(AdminRecoveryController.class);
        for (Method method : AdminRecoveryController.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
            HandlerMethod action = new HandlerMethod(controller, method);
            MockHttpServletResponse response = new MockHttpServletResponse();
            request.setAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT, Instant.now().minusSeconds(601));
            boolean read = method.isAnnotationPresent(GetMapping.class);
            assertThat(check.preHandle(request, response, action)).isEqualTo(read);
            if (!read) {
                assertThat(response.getStatus()).isEqualTo(403);
                assertThat(response.getContentAsString()).contains("ADMIN_RELOGIN_REQUIRED");
            }
            request.setAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT, Instant.now());
            assertThat(check.preHandle(request, new MockHttpServletResponse(), action)).isTrue();
        }
    }
}

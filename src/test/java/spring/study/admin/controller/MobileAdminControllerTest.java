package spring.study.admin.controller;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import spring.study.admin.config.BugAdminSecurityConfig;
import spring.study.admin.config.IpBlockSecurityConfig;
import spring.study.admin.entity.BlockedIp;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.admin.facade.MobileAdminApiFacade;
import spring.study.admin.component.ServiceReview;
import spring.study.admin.service.AccountFlowService;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.admin.service.LoginMonitor;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.RateLimitTestConfig;
import spring.study.common.dto.PageView;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.service.JwtCookieService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.member.service.MemberService;
import spring.study.report.facade.BugReportApiFacade;
import spring.study.report.service.BugReportService;
import spring.study.notification.service.NotificationService;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(MobileAdminControllerTest.Config.class)
@WebAppConfiguration
class MobileAdminControllerTest {
    @Autowired WebApplicationContext context;
    @Autowired MemberService members;
    @Autowired BugReportService bugs;
    @Autowired ServiceReview review;
    @Autowired LoginMonitor logins;
    @Autowired IpBlockService blocks;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void onlyAdminCanReadMemberPagesAndTheNativeMappingIsUnambiguous() throws Exception {
        String path = "/admin/memberCheck";
        mvc.perform(get(path).param("native", "1").with(user("viewer"))).andExpect(status().isForbidden());
        when(members.findAll(0, 20)).thenReturn(PageView.of(Page.empty()));
        mvc.perform(get(path).param("native", "1").with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.list").isArray()).andExpect(jsonPath("$.totalPages").isNumber());
        verify(members, times(1)).findAll(0, 20);
    }

    @Test
    void loginMetricsRequireAdminAndStayOutOfHttpCaches() throws Exception {
        String path = "/admin/login-security";
        mvc.perform(get(path).param("native", "1").with(user("viewer"))).andExpect(status().isForbidden());
        when(logins.snapshot()).thenReturn(new LoginMonitor.Snapshot(
                Map.of("failure", 7L), List.of(), List.of(), List.of(), 25));
        mvc.perform(get(path).param("native", "1").with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.result").value(10)).andExpect(jsonPath("$.stats.totals.failure").value(7))
                .andExpect(jsonPath("$.stats.locks").isArray()).andExpect(jsonPath("$.failedMail").value(0));
    }

    @Test
    void serviceReviewReturnsOnlyTheNativeFields() throws Exception {
        when(review.overview()).thenReturn(new ServiceReview.Overview(
                new spring.study.admin.dto.Audit(null, 3, 0, List.of()), List.of(), List.of(),
                new spring.study.admin.dto.DeploymentInfo("release", false, null), List.of("weekReview")));
        mvc.perform(get("/admin/service-review").param("native", "1").with(user("operator").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.audit.checked").value(3)).andExpect(jsonPath("$.pushRows").isArray())
                .andExpect(jsonPath("$.days").isArray()).andExpect(jsonPath("$.release.commit").value("release"))
                .andExpect(jsonPath("$.features[0]").value("weekReview")).andExpect(jsonPath("$.adminTab").doesNotExist());
    }

    @Test
    void formCredentialsRemainScopedToTheCorrespondingAdminPage() throws Exception {
        UserRequestPostProcessor operator = user("operator").roles("ADMIN");
        when(bugs.list(0)).thenReturn(Page.empty());
        when(bugs.history(List.of())).thenReturn(java.util.Map.of());
        mvc.perform(get("/admin/report/bugs").param("native", "1").with(operator))
                .andExpect(status().isOk()).andExpect(cookie().exists("ADMIN-BUG-CSRF"))
                .andExpect(jsonPath("$.token").isNotEmpty());
        when(blocks.previousAutomaticBlocks()).thenReturn(List.of(
                new BlockedIp("192.0.2.1", null, "LOGIN_FAILURES", "/login", 401)));
        mvc.perform(get("/admin/ip-blocks").param("native", "1").with(operator)
                        .header("X-Forwarded-For", "192.0.2.9"))
                .andExpect(status().isOk()).andExpect(cookie().exists("ADMIN-IP-BLOCK-CSRF"))
                .andExpect(jsonPath("$.connection.ignoredHeaders").value(true))
                .andExpect(jsonPath("$.connection.route").isNotEmpty())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.list").isEmpty()).andExpect(jsonPath("$.result").value(10))
                .andExpect(jsonPath("$.previousBlocks[0].rule").value("LOGIN_FAILURES"))
                .andExpect(jsonPath("$.previousBlocks[0].ipAddress").value("192.0.2.1"))
                .andExpect(jsonPath("$.previousBlocks[0].requestPath").doesNotExist())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    @Import({RateLimitTestConfig.class, BugAdminSecurityConfig.class, IpBlockSecurityConfig.class,
            MobileAdminController.class, MobileAdminApiFacade.class, BugReportApiFacade.class, AdminViewController.class})
    static class Config {
        @Bean SecurityFilterChain rest(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).build();
        }
        @Bean JwtAuthenticationFilter filter() { return JwtFilterFixture.anonymous(mock(JwtCookieService.class)); }
        @Bean AdminViewFacade views() { return mock(AdminViewFacade.class); }
        @Bean MemberService members() { return mock(MemberService.class); }
        @Bean ForbiddenService words() { return mock(ForbiddenService.class); }
        @Bean SystemIncidentService incidents() { return mock(SystemIncidentService.class); }
        @Bean AccountFlowService flow() { return mock(AccountFlowService.class); }
        @Bean BugReportService bugs() { return mock(BugReportService.class); }
        @Bean NotificationService notifications() { return mock(NotificationService.class); }
        @Bean IpBlockService blocks() { return mock(IpBlockService.class); }
        @Bean IpBlockClientAddress clientAddress() { return new IpBlockClientAddress(List.of()); }
        @Bean EmailVerificationService emails() { return mock(EmailVerificationService.class); }
        @Bean ServiceReview review() { return mock(ServiceReview.class); }
        @Bean LoginMonitor logins() { return mock(LoginMonitor.class); }
        @Bean SecurityMailQueue notices() { return mock(SecurityMailQueue.class); }
    }
}

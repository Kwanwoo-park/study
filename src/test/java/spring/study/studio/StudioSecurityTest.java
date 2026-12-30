package spring.study.studio;

import jakarta.servlet.http.Cookie;
import spring.study.common.trace.TraceFlow;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import spring.study.common.component.RateLimitTestConfig;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.service.JwtCookieService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.studio.ops.*;
import spring.study.admin.component.ApiMetrics;
import spring.study.admin.service.SystemIncidentService;
import spring.study.chat.client.ChatDevices;
import java.util.List;
import java.util.Set;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(StudioSecurityTest.Config.class)
@WebAppConfiguration
class StudioSecurityTest {
    @Autowired WebApplicationContext context;
    @Autowired OpsControls toggles;
    MockMvc mvc;
    private final Member me=Member.builder().id(1L).email("user@example.test").pwd("unused").role(Role.USER).build();
    private final Member admin=Member.builder().id(2L).email("admin@example.test").pwd("unused").role(Role.ADMIN).build();

    @BeforeEach void init() {
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void onlyMembersSeeWorkspaceAndOnlyAdminsSeeOperations() throws Exception {
        mvc.perform(get("/studio")).andExpect(status().isUnauthorized());
        mvc.perform(get("/studio").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("내 작업실")))
                .andExpect(content().string(not(containsString("mobile-view"))))
                .andExpect(content().string(not(containsString("data-admin-console"))));
        mvc.perform(get("/studio").with(user(admin))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-admin-console")))
                .andExpect(content().string(not(containsString("/js/admin/operations.mjs"))));
        mvc.perform(get("/api/studio/admin/ops").with(user(me))).andExpect(status().isForbidden());
    }

    @Test void adminChangesRequireMatchingBrowserToken() throws Exception {
        String path="/api/studio/admin/flags/cinema?enabled=false";
        mvc.perform(put(path).with(user(admin)).header("X-Study-Client","native")).andExpect(status().isForbidden());
        MockHttpServletResponse csrf = mvc.perform(get("/api/studio/token").with(user(admin))).andExpect(status().isOk())
                .andReturn().getResponse();
        String token = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(csrf.getContentAsString()).get("token").asString();
        Cookie cookie = csrf.getCookie("STUDIO-CSRF");
        mvc.perform(put(path).with(user(me)).cookie(cookie).header("X-XSRF-TOKEN",token)).andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(admin)).cookie(cookie).header("X-XSRF-TOKEN",token)).andExpect(status().isOk());
        for (String api : List.of("traces", "resources", "jobs", "audits", "ops/overview", "ops/usage", "ops/performance"))
            mvc.perform(get("/api/studio/admin/" + api).with(user(me))).andExpect(status().isForbidden());
        String job = "/api/studio/admin/jobs/RedisMonitor.sample";
        mvc.perform(post(job).with(user(admin))).andExpect(status().isForbidden());
        mvc.perform(post(job).with(user(me)).cookie(cookie).header("X-XSRF-TOKEN",token)).andExpect(status().isForbidden());
        mvc.perform(post(job).with(user(admin)).cookie(cookie).header("X-XSRF-TOKEN",token)).andExpect(status().isOk());
        verify(context.getBean(JobMonitor.class)).trigger("RedisMonitor.sample");
        verify(toggles).toggle("cinema",false);
    }

    @Test void consoleReadsOnlyTheSelectedPanelAndKeepsTheMobileResponse() throws Exception {
        OpsStore store = context.getBean(OpsStore.class);
        OpsMonitor monitor = context.getBean(OpsMonitor.class);
        ChatDevices devices = context.getBean(ChatDevices.class);
        when(monitor.sample()).thenReturn(new OpsMonitor.AlertSample(null, Set.of()));
        when(context.getBean(SystemIncidentService.class).countUnacknowledged()).thenReturn(3L);
        when(context.getBean(JobMonitor.class).failedCount()).thenReturn(1L);
        UsageStatistics usage = context.getBean(UsageStatistics.class);
        when(usage.trends(any())).thenReturn(new UsageStatistics.Trends(List.of(), List.of()));
        String path = "/api/studio/admin/ops";
        mvc.perform(get(path + "/overview").with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.unacknowledged").value(3)).andExpect(jsonPath("$.failedJobs").value(1))
                .andExpect(jsonPath("$.sample.alerts").isEmpty()).andExpect(jsonPath("$.audits").doesNotExist());
        verifyNoInteractions(store, devices);
        verify(monitor, never()).slow();
        mvc.perform(get(path + "/performance").with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.routes").isArray()).andExpect(jsonPath("$.chatClients").doesNotExist());
        verify(monitor).slow();
        verifyNoInteractions(devices);
        verify(store, never()).audience();
        verifyNoInteractions(usage);
        mvc.perform(get(path + "/usage").with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.trends.daily").isArray()).andExpect(jsonPath("$.trends.hourly").isArray())
                .andExpect(jsonPath("$.chatClients").isMap()).andExpect(jsonPath("$.builds").doesNotExist());
        verify(store, never()).list(eq("audit"), anyInt());
        mvc.perform(get(path).with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.trends").doesNotExist())
                .andExpect(jsonPath("$.routes").isArray()).andExpect(jsonPath("$.audits").isArray())
                .andExpect(jsonPath("$.chatClients").isMap()).andExpect(jsonPath("$.alerts").isArray());
        verify(store).list("audit", 100);
        verify(usage).trends(any());
    }

    @Configuration @EnableWebSecurity @EnableWebMvc
    @Import({RateLimitTestConfig.class,StudioSecurity.class,StudioPage.class, Operations.class, Diagnostics.class,
            OperationsApiFacade.class, AuditHistoryController.class})
    static class Config {
        @Bean JwtAuthenticationFilter jwt() {return JwtFilterFixture.anonymous(mock(JwtCookieService.class));}
        @Bean Maintenance maintenance() {return mock(Maintenance.class);}
        @Bean OpsControls controls() {return mock(OpsControls.class);}
        @Bean OpsMonitor monitor() {return mock(OpsMonitor.class);}
        @Bean OpsStore store() {return mock(OpsStore.class);}
        @Bean UsageStatistics usage() {return mock(UsageStatistics.class);}
        @Bean SystemIncidentService incidents() {return mock(SystemIncidentService.class);}
        @Bean AuditHistory audits() {return mock(AuditHistory.class);}
        @Bean ResourceHistory resources() {return mock(ResourceHistory.class);}
        @Bean spring.study.chat.client.ChatDevices chatDevices() { return mock(spring.study.chat.client.ChatDevices.class); }
        @Bean JobMonitor jobs() {return mock(JobMonitor.class);}
        @Bean TraceTimeline traces() {return mock(TraceTimeline.class);}
        @Bean ApiMetrics metrics() {return new ApiMetrics(new TraceFlow());}
        @Bean ThymeleafViewResolver viewResolver() {
            ClassLoaderTemplateResolver templates = new ClassLoaderTemplateResolver();
            templates.setPrefix("templates/");
            templates.setSuffix(".html");
            templates.setCharacterEncoding("UTF-8");
            SpringTemplateEngine engine = new SpringTemplateEngine();
            engine.setTemplateResolver(templates);
            ThymeleafViewResolver views = new ThymeleafViewResolver();
            views.setTemplateEngine(engine);
            views.setCharacterEncoding("UTF-8");
            return views;
        }
    }
}

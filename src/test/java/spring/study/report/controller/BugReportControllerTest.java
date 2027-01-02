package spring.study.report.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.component.MobileViewModelAdvice;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.report.dto.BugReportItem;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.entity.BugProgress;
import spring.study.report.facade.BugReportApiFacade;
import spring.study.report.facade.BugReportViewFacade;
import spring.study.report.service.BugReportService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(BugReportControllerTest.Config.class)
@WebAppConfiguration
class BugReportControllerTest {
    private static final String BODY = """
            {"title":"전송 실패","description":"사진을 선택하면 멈춰요","reporterId":99}
            """;
    @MockitoBean BugReportApiFacade reports;
    @MockitoBean BugReportService queries;
    private MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    private Member login(Role role) {
        Member member = Member.builder().id(7L).email("member@example.test").profile(Member.DEFAULT_PROFILE).role(role).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(member, null, member.getAuthorities()));
        return member;
    }

    @Test
    void requiresAnActiveMember() throws Exception {
        mvc.perform(get("/bug-report")).andExpect(redirectedUrl("/member/login?url=/bug-report"));
        mvc.perform(post("/api/bug-reports").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        login(Role.DENIED);
        mvc.perform(post("/api/bug-reports").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(reports, queries);
    }

    @Test
    void memberCanSubmitOnlyAsSelfAndCannotReadBack() throws Exception {
        Member member = login(Role.USER);
        String form = mvc.perform(get("/bug-report").header("User-Agent", "Android"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(form).contains("href=\"/bug-report\"", "action=\"/api/bug-reports\"", "mobile-view")
                .containsOnlyOnce("class=\"support-links tools-links\"")
                .containsSubsequence("id=\"bugReportForm\"", "<aside class=\"tools-side\"", "id=\"history\"", "</aside>")
                .contains("class=\"container tools-page report-page\"", "class=\"study-footer\"", "class=\"tools-heading\"",
                        "href=\"/bug-report\" aria-current=\"page\"", "id=\"notification-banner\"")
                .doesNotContain("/admin/report/bugs");
        Files.writeString(Files.createDirectories(Path.of("build", "standalone-pages")).resolve("support-bugs.html"), form);
        mvc.perform(post("/api/bug-reports").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(reports).submit(member, new BugReportRequest("전송 실패", null, "사진을 선택하면 멈춰요"));
        mvc.perform(get("/admin/report/bugs")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/report/bugs/1").param("state", "FIXED")).andExpect(status().isForbidden());
        verifyNoMoreInteractions(reports, queries);
    }

    @Test
    void rejectsBlankAndOversizedFields() throws Exception {
        login(Role.USER);
        for (String body : List.of(BODY.replace("전송 실패", "  "), BODY.replace("사진을 선택하면 멈춰요", " "),
                BODY.replace("전송 실패", "가".repeat(101)), BODY.replace("사진을 선택하면 멈춰요", "나".repeat(2001)),
                BODY.replace("\"reporterId\":99", "\"screen\":\"" + "다".repeat(101) + "\""))) {
            mvc.perform(post("/api/bug-reports").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        }
        verifyNoInteractions(reports, queries);
    }

    @Test
    void adminCanReadEscapedDetailsAndPageThroughReports() throws Exception {
        login(Role.ADMIN);
        BugReportItem item = new BugReportItem(22L, "<제목>", "채팅방", "<script>bad()</script>",
                LocalDateTime.of(2026, 12, 14, 10, 30), 7L, "작성자", "1e702f9e-3687-448b-8307-0938e61bc924");
        when(queries.list(1)).thenReturn(new PageImpl<>(List.of(item), PageRequest.of(1, 20), 41));
        BugProgress fixed = new BugProgress(
                spring.study.report.entity.BugProgress.State.FIXED, 7L, "release-5", 42L, "<처리 메모>");
        when(queries.history(List.of(22L))).thenReturn(java.util.Map.of(22L, List.of(fixed)));
        String html = mvc.perform(get("/admin/report/bugs").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/admin/operations?trace=1e702f9e-3687-448b-8307-0938e61bc924",
                "aria-label=\"신고·상소 관리\"", "href=\"/admin/report/bugs\" aria-current=\"page\"")
                .containsOnlyOnce("id=\"notification-banner\"").containsOnlyOnce("/js/common/common.js");
        Files.writeString(Files.createDirectories(Path.of("build", "standalone-pages")).resolve("admin-bugs.html"), html);
        assertThat(html).contains("수정 완료", "release-5", "&lt;처리 메모&gt;", "/admin/system/incidents?id=42");
        assertThat(html).contains("총 41건", "#22", "2026-12-14 10:30", "작성자 (회원 #7)", "채팅방",
                "&lt;제목&gt;", "&lt;script&gt;bad()&lt;/script&gt;", "/admin/report/bugs?page=0", "/admin/report/bugs?page=2")
                .doesNotContain("<script>bad()");
        when(queries.list(0)).thenReturn(Page.empty());
        mvc.perform(get("/admin/report/bugs")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("아직 접수된 버그 신고가 없습니다.")));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    @Import({BugReportController.class, BugReportViewFacade.class, JwtManager.class, CommonApiFacade.class, GlobalExceptionHandler.class, MobileViewModelAdvice.class})
    static class Config {
        @Bean
        ThymeleafViewResolver viewResolver(ApplicationContext context) {
            SpringResourceTemplateResolver templates = new SpringResourceTemplateResolver();
            templates.setApplicationContext(context);
            templates.setPrefix("classpath:/templates/");
            templates.setSuffix(".html");
            templates.setCharacterEncoding("UTF-8");
            SpringTemplateEngine engine = new SpringTemplateEngine();
            engine.setTemplateResolver(templates);
            engine.addDialect(new SpringSecurityDialect());
            ThymeleafViewResolver resolver = new ThymeleafViewResolver();
            resolver.setTemplateEngine(engine);
            resolver.setCharacterEncoding("UTF-8");
            return resolver;
        }
    }
}

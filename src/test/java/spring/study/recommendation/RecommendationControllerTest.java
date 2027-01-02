package spring.study.recommendation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import spring.study.common.component.RateLimitTestConfig;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.service.JwtCookieService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.recommendation.component.VideoEditor;
import spring.study.recommendation.config.RecommendationSecurityConfig;
import spring.study.recommendation.controller.RecommendationController;
import spring.study.recommendation.controller.MobileRecommendationController;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.facade.RecommendationApiFacade;
import spring.study.recommendation.facade.RecommendationViewFacade;
import spring.study.recommendation.service.RecommendationService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static spring.study.recommendation.service.RecommendationService.SaveResult.SAVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(RecommendationControllerTest.Config.class)
@WebAppConfiguration
class RecommendationControllerTest {
    private static final String PAGE = "/admin/recommendation";
    private static final String WATCH = "/recommendation";
    private static final String LINK = "https://youtu.be/M7lc1UVf-VE";
    private static final VideoItem YOUTUBE = new VideoItem(2, "나의 <영상>", VideoLink.parse(LINK).orElseThrow(), null, 42, 3723);
    private static final VideoItem FILE = item(1, "두 번째", "https://cdn.example.test/movie.mp4");

    @Autowired WebApplicationContext context;
    @Autowired RecommendationService videos;
    private final RequestPostProcessor viewer = user(member(Role.USER));
    private final RequestPostProcessor admin = user(member(Role.ADMIN));
    private MockMvc mvc;
    private MockHttpServletResponse adminForm;

    @BeforeEach
    void setUp() {
        reset(videos);
        when(videos.list(anyInt())).thenReturn(Page.empty());
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void onlyAdminsWithAFormTokenCanPublishOrRemove() throws Exception {
        mvc.perform(get(PAGE)).andExpect(status().isUnauthorized());
        mvc.perform(get(PAGE).with(viewer)).andExpect(status().isForbidden());
        for (String path : List.of(PAGE, PAGE + "/remove")) {
            mvc.perform(withToken(post(path).with(viewer).param("url", LINK)))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path).with(admin).param("url", LINK))
                    .andExpect(status().isForbidden());
        }
        verify(videos, never()).save(any());
        verify(videos, never()).remove(anyInt());

        when(videos.save(any())).thenReturn(SAVED);
        mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK)))
                .andExpect(redirectedUrl(PAGE + "?saved"));
        verify(videos).save(item(null, null, LINK));
        mvc.perform(withToken(post(PAGE + "/remove").with(admin)))
                .andExpect(redirectedUrl(PAGE + "?missing"));
        verify(videos, never()).remove(anyInt());
        when(videos.remove(2)).thenReturn(true);
        mvc.perform(withToken(post(PAGE + "/remove").with(admin).param("id", "2")))
                .andExpect(redirectedUrl(PAGE + "?removed&page=0"));
        verify(videos).remove(2);
    }

    @Test
    void invalidInputKeepsPublishedVideosAndDoesNotCreateAPreview() throws Exception {
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(FILE)));
        for (MockHttpServletRequestBuilder invalid : List.of(
                post(PAGE).param("url", "https://example.test/"),
                post(PAGE).param("url", LINK).param("thumbnail", "javascript:alert(1)"),
                post(PAGE).param("url", LINK).param("title", "가".repeat(121)),
                post(PAGE).param("url", LINK).param("duration", "0:00"),
                post(PAGE).param("url", LINK).param("duration", "3:60"),
                post(PAGE).param("url", LINK).param("duration", "1:62:00"),
                post(PAGE).param("url", LINK).param("duration", "-1:00"),
                post(PAGE).param("url", LINK).param("duration", "12abc"))) {
            assertThat(html(withToken(invalid.with(admin)), model().attributeExists("error")))
                    .contains(FILE.title()).doesNotContain("<iframe");
        }
        verify(videos, never()).save(any());
        verify(videos, never()).remove(anyInt());
    }

    @Test
    void previewDoesNotPublishOrAutoplayAndSaveConvertsDurationToSeconds() throws Exception {
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.save(any())).thenReturn(SAVED);
        String preview = html(withToken(post(PAGE).with(admin).param("url", LINK)
                .param("duration", "3:25").param("preview", "true")));
        assertThat(preview).contains("youtube-nocookie.com/embed/M7lc1UVf-VE", FILE.title(), "datetime=\"PT205S\"", "enablejsapi=1")
                .doesNotContain("autoplay=1", "data-video-id=");
        verify(videos, never()).save(any());
        mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK).param("duration", "3:25")))
                .andExpect(redirectedUrl(PAGE + "?saved"));
        verify(videos).save(new VideoItem(null, null, YOUTUBE.link(), null, 0, 205));
    }

    @Test
    void editingKeepsTheIdAndUsesTheProvidedCover() throws Exception {
        when(videos.find(2)).thenReturn(Optional.of(YOUTUBE));
        when(videos.save(any())).thenReturn(SAVED);
        adminForm = page(get(PAGE).param("edit", "2").with(admin));
        assertThat(adminForm.getContentAsString()).contains("name=\"id\" value=\"2\"", "value=\"1:02:03\"", "나의 &lt;영상&gt;");
        mvc.perform(withToken(post(PAGE).with(admin).param("id", "2").param("url", FILE.link().url())
                        .param("title", "   바뀐 제목  ").param("thumbnail", "https://example.test/image.jpg")))
                .andExpect(redirectedUrl(PAGE + "?updated&page=0"));
        verify(videos).save(new VideoItem(2, "바뀐 제목", FILE.link(), "https://example.test/image.jpg"));
    }

    @Test
    void guestsCannotWatchAndOneVideoStillStartsImmediately() throws Exception {
        mvc.perform(get(WATCH).param("embedded", "true"))
                .andExpect(redirectedUrl("/member/login?url=/recommendation"));
        mvc.perform(get(WATCH).param("id", "2").param("page", "1"))
                .andExpect(redirectedUrl("/member/login?url=%2Frecommendation%3Fid%3D2%26page%3D1"));
        verifyNoInteractions(videos);
        assertThat(html(get(WATCH).with(viewer))).doesNotContain("<iframe", "<video", "data-save-video=");
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(YOUTUBE)));
        String web = html(get(WATCH).with(viewer), header().string("Cache-Control", "no-store"));
        assertThat(web).containsOnlyOnce("<iframe").contains("autoplay=1&amp;mute=1", "nav-video", "조회수 42회",
                        "enablejsapi=1", "recommendation/watch.mjs", "data-video-id=\"2\"", "datetime=\"PT3723S\"")
                .doesNotContain("<video", "video-form");
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void savedLinksRespectMembershipEvenAfterRemovalOrPagination() throws Exception {
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.findSaved(7L, 2)).thenReturn(Optional.of(YOUTUBE)).thenReturn(Optional.empty());
        assertThat(html(get(WATCH).param("saved", "true").param("id", "2").with(viewer),
                model().attribute("selected", YOUTUBE))).containsOnlyOnce("<iframe");
        assertThat(html(get(WATCH).param("saved", "true").param("id", "2").with(viewer),
                model().attributeDoesNotExist("selected"), model().attributeExists("error")))
                .doesNotContain("<iframe", "<video");
        verify(videos, never()).find(2);
    }

    @Test
    void aGalleryRendersOnlyTheChosenPlayerAndKeepsAppNavigationEmbedded() throws Exception {
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(YOUTUBE, FILE), PageRequest.of(0, 2), 3));
        String gallery = html(get(WATCH).with(viewer));
        assertThat(gallery).contains("나의 &lt;영상&gt;", FILE.title(), "id=2", "id=1", "rel=\"next\"", ">1:02:03</time>")
                .containsOnlyOnce("datetime=\"PT3723S\"")
                .doesNotContain("<iframe", "<video", "video-form", YOUTUBE.title(), "data-video-id=", "PT0S");
        String app = html(get(WATCH).param("embedded", "true").param("id", "1").with(viewer));
        assertThat(app).containsOnlyOnce("<video").contains("movie.mp4", "autoplay", "muted", "controls",
                        "id=2&amp;page=0&amp;embedded=true", "page=1&amp;embedded=true")
                .doesNotContain("<iframe", "nav-video", "video-form");
        for (String page : List.of(gallery, app)) {
            assertThat(page).containsOnlyOnce("id=\"tools-drawer\"")
                    .containsSubsequence("id=\"video-results\"", "class=\"video-catalog\"", "<aside class=\"tools-side\"",
                            "aria-label=\"추천 목록\"", "aria-current=\"page\">전체", "나중에 보기", "id=\"video-discover\"", "</aside>");
        }
        Path output = Files.createDirectories(Path.of("build", "standalone-pages"));
        Files.writeString(output.resolve("recommendation.html"), gallery);
        Files.writeString(output.resolve("recommendation-embedded.html"), app);
        assertThat(html(get(WATCH).param("id", "99").with(viewer), model().attributeExists("error")))
                .contains("data-save-video=\"1\"").doesNotContain("<iframe", "<video");
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void savingFromTheEmbeddedCatalogRequiresCsrfAndDoesNotAutoplay() throws Exception {
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(YOUTUBE)));
        when(videos.savedIds(7L, List.of(2))).thenReturn(List.of(2));
        MockHttpServletResponse page = page(get(WATCH).param("saved", "true").param("embedded", "true").with(viewer));
        assertThat(page.getContentAsString()).contains("aria-pressed=\"true\"", "saved=true", "data-save-video=\"2\"", "datetime=\"PT3723S\"")
                .doesNotContain("<iframe", "<video", "data-video-id=");
        String path = WATCH + "/2/save";
        mvc.perform(post(path).param("saved", "false").with(viewer)).andExpect(status().isForbidden());
        when(videos.setSaved(7L, 2, false)).thenReturn(true);
        mvc.perform(playerPost(path, page).param("saved", "false").with(viewer)).andExpect(status().isNoContent());
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void viewEventsRequireAnAuthenticatedMemberAndAPlayerToken() throws Exception {
        VideoItem video = new VideoItem(1, FILE.title(), FILE.link(), null, 1234L);
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(video)));
        MockHttpServletResponse page = page(get(WATCH).with(viewer), cookie().exists("VIDEO-VIEW-CSRF"));
        assertThat(page.getContentAsString()).contains("조회수 1,234회");
        String path = WATCH + "/1/view";
        mvc.perform(post(path).with(viewer)).andExpect(status().isForbidden());
        mvc.perform(playerPost(path, page)).andExpect(status().isUnauthorized());
        verify(videos, never()).recordView(anyInt(), anyLong());

        when(videos.recordView(1, 7L)).thenReturn(Optional.of(1235L));
        mvc.perform(playerPost(path, page).with(viewer))
                .andExpect(status().isOk()).andExpect(content().string("1235"));
        mvc.perform(playerPost(WATCH + "/99/view", page).with(viewer))
                .andExpect(status().isNoContent());
    }

    @Test
    void nativeMemberCatalogUsesViewerAndOnlyTheSavedSelection() throws Exception {
        mvc.perform(get(WATCH).param("native", "1")).andExpect(status().isUnauthorized());
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.findSaved(7L, 1)).thenReturn(Optional.of(FILE));
        when(videos.savedIds(7L, List.of(1))).thenReturn(List.of(1));
        mvc.perform(get(WATCH).with(viewer).param("native", "1")
                        .param("saved", "true").param("id", "1"))
                .andExpect(status().isOk()).andExpect(cookie().exists("VIDEO-VIEW-CSRF"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.selected.link.url").value(FILE.link().url()))
                .andExpect(jsonPath("$.savedIds[0]").value(1))
                .andExpect(jsonPath("$.csrf").isNotEmpty());
        verify(videos, never()).recordView(anyInt(), anyLong());
        verify(videos, never()).find(anyInt());
    }

    @Test
    void nativeEditorRequiresAdminAndCsrfAndSharesFormValidation() throws Exception {
        mvc.perform(get(PAGE).with(viewer).param("native", "1"))
                .andExpect(status().isForbidden());
        mvc.perform(get(PAGE).param("native", "1").with(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.csrf").isNotEmpty())
                .andExpect(cookie().exists("ADMIN-VIDEO-CSRF"));
        String invalid = "{\"url\":\"invalid\"}";
        mvc.perform(post(PAGE).param("native", "1").with(admin)
                .contentType("application/json").content(invalid)).andExpect(status().isForbidden());
        mvc.perform(withToken(post(PAGE).param("native", "1").with(admin)
                .contentType("application/json").content(invalid)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        when(videos.remove(51)).thenReturn(true);
        mvc.perform(withToken(post(PAGE + "/remove").param("native", "1").param("id", "51").with(admin)))
                .andExpect(status().isNoContent());
        verify(videos).remove(51);
    }

    @Test
    void nativePreviewValidatesWithoutPublishingOrCountingAView() throws Exception {
        String path = PAGE + "/preview";
        String body = "{\"url\":\"" + LINK + "\",\"duration\":\"3:25\"}";
        mvc.perform(post(path).param("native", "1").with(admin)
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(withToken(post(path).param("native", "1").with(admin)
                .contentType("application/json").content(body)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.result").value(10)).andExpect(jsonPath("$.link.provider").value("YouTube"))
                .andExpect(jsonPath("$.durationSeconds").value(205));
        verify(videos, never()).save(any());
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void nativeSaveReturnsApiResultsWithoutLoadingEditorPages() throws Exception {
        MockHttpServletRequestBuilder request = withToken(post(PAGE).param("native", "1").with(admin)
                .contentType("application/json").content("{\"id\":7,\"url\":\"" + LINK + "\"}"));
        clearInvocations(videos);
        when(videos.save(any())).thenReturn(RecommendationService.SaveResult.DUPLICATE,
                RecommendationService.SaveResult.MISSING, SAVED);
        mvc.perform(request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("이미 등록한 영상입니다. 목록에서 해당 영상을 수정해 주세요."));
        mvc.perform(request).andExpect(status().isNotFound());
        mvc.perform(request).andExpect(status().isNoContent());
        verify(videos, never()).list(anyInt());
    }

    private static VideoItem item(Integer id, String title, String link) {
        return new VideoItem(id, title, VideoLink.parse(link).orElseThrow(), null);
    }

    private MockHttpServletResponse page(MockHttpServletRequestBuilder request, ResultMatcher... checks) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andExpectAll(checks).andReturn().getResponse();
    }

    private String html(MockHttpServletRequestBuilder request, ResultMatcher... checks) throws Exception {
        return page(request, checks).getContentAsString();
    }

    private MockHttpServletRequestBuilder playerPost(String path, MockHttpServletResponse page) throws Exception {
        Matcher token = Pattern.compile("name=\"video-csrf\"\\s+content=\"([^\"]+)\"").matcher(page.getContentAsString());
        assertThat(token.find()).isTrue();
        return post(path).cookie(page.getCookie("VIDEO-VIEW-CSRF")).header("X-XSRF-TOKEN", token.group(1));
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) throws Exception {
        if (adminForm == null) adminForm = page(get(PAGE).with(admin), cookie().exists("ADMIN-VIDEO-CSRF"));
        Matcher token = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(adminForm.getContentAsString());
        assertThat(token.find()).isTrue();
        return request.cookie(adminForm.getCookie("ADMIN-VIDEO-CSRF")).param("_csrf", token.group(1));
    }

    private Member member(Role role) {
        return Member.builder().id(7L).email("member@example.test").pwd("unused").role(role).build();
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    @Import({RateLimitTestConfig.class, RecommendationSecurityConfig.class, RecommendationController.class,
            MobileRecommendationController.class, RecommendationApiFacade.class, RecommendationViewFacade.class, VideoEditor.class, JwtManager.class})
    static class Config {
        @Bean RecommendationService videos() { return mock(RecommendationService.class); }

        @Bean
        JwtAuthenticationFilter jwtFilter() {
            return JwtFilterFixture.anonymous(mock(JwtCookieService.class));
        }

        @Bean
        ThymeleafViewResolver viewResolver() {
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

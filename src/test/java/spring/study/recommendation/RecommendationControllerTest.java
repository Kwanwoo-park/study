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
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import spring.study.recommendation.config.RecommendationSecurityConfig;
import spring.study.recommendation.controller.RecommendationController;
import spring.study.recommendation.controller.MobileRecommendationController;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.facade.RecommendationFacade;
import spring.study.recommendation.service.RecommendationService;

import java.util.List;
import java.util.Optional;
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
    private static final VideoItem YOUTUBE = item(2, "나의 <영상>", LINK);
    private static final VideoItem FILE = item(1, "두 번째", "https://cdn.example.test/movie.mp4");

    @Autowired WebApplicationContext context;
    @Autowired RecommendationService videos;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        reset(videos);
        when(videos.list(anyInt())).thenReturn(Page.empty());
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void onlyAdminsWithAFormTokenCanPublishOrRemove() throws Exception {
        mvc.perform(get(PAGE)).andExpect(status().isUnauthorized());
        mvc.perform(get(PAGE).with(user(member(Role.USER)))).andExpect(status().isForbidden());
        for (var path : new String[] {PAGE, PAGE + "/remove"}) {
            mvc.perform(withToken(post(path).with(user(member(Role.USER))).param("url", LINK)))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path).with(user(member(Role.ADMIN))).param("url", LINK))
                    .andExpect(status().isForbidden());
        }
        verify(videos, never()).save(any());
        verify(videos, never()).remove(anyInt());

        var admin = user(member(Role.ADMIN));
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
    void previewAndInvalidInputLeaveTheListUntouched() throws Exception {
        var admin = user(member(Role.ADMIN));
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(FILE)));
        var preview = mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK).param("preview", "true")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(preview).contains("아직 저장하지 않았습니다", "youtube-nocookie.com/embed/M7lc1UVf-VE", "두 번째")
                .doesNotContain("autoplay=1", "recommendation-views.js");
        for (var invalid : List.of(
                post(PAGE).param("url", "https://example.test/"),
                post(PAGE).param("url", LINK).param("thumbnail", "javascript:alert(1)"),
                post(PAGE).param("url", LINK).param("title", "가".repeat(121)))) {
            var response = mvc.perform(withToken(invalid.with(admin)))
                    .andExpect(status().isOk()).andExpect(model().attributeExists("error"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(response).contains("두 번째").doesNotContain("<iframe");
        }
        verify(videos, never()).save(any());
        verify(videos, never()).remove(anyInt());
    }

    @Test
    void durationIsShownInTheCatalogSavedListPlayerAndEditor() throws Exception {
        var video = new VideoItem(2, "긴 영상", YOUTUBE.link(), null, 42, 3723);
        var list = new PageImpl<>(List.of(video, FILE));
        when(videos.list(0)).thenReturn(list);
        when(videos.saved(7L, 0)).thenReturn(list);
        when(videos.find(2)).thenReturn(Optional.of(video));
        var viewer = user(member(Role.USER));
        for (var request : List.of(get(WATCH).with(viewer),
                get(WATCH).param("embedded", "true").param("saved", "true").with(viewer))) {
            var html = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(html).containsOnlyOnce("datetime=\"PT3723S\"")
                    .contains(">1:02:03</time>", "영상 길이 1:02:03", "조회수 42회")
                    .doesNotContain("PT0S", ">0:00</time>", "<iframe", "<video");
        }
        var editor = mvc.perform(get(PAGE).param("edit", "2").with(user(member(Role.ADMIN))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(editor).contains("value=\"1:02:03\"", ">1:02:03</time>");
        var selected = mvc.perform(get(WATCH).param("id", "2").with(viewer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(selected).containsOnlyOnce("<iframe");
        assertThat(org.springframework.util.StringUtils.countOccurrencesOf(selected, ">1:02:03</time>")).isEqualTo(2);
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void adminPreviewsAndSavesDurationAndCanCorrectInvalidInput() throws Exception {
        var admin = user(member(Role.ADMIN));
        when(videos.save(any())).thenReturn(SAVED);
        for (String invalid : List.of("0:00", "3:60", "1:62:00", "-1:00", "12abc")) {
            mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK).param("duration", invalid)))
                    .andExpect(status().isOk()).andExpect(model().attributeExists("error"));
        }
        var preview = mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK)
                        .param("duration", "3:25").param("preview", "true")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(preview).contains("datetime=\"PT205S\"", ">3:25</time>", "enablejsapi=1")
                .doesNotContain("autoplay=1", "recommendation-views.js");
        verify(videos, never()).save(any());
        mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK).param("duration", "3:25")))
                .andExpect(redirectedUrl(PAGE + "?saved"));
        verify(videos).save(new VideoItem(null, null, YOUTUBE.link(), null, 0, 205));
    }

    @Test
    void editingKeepsTheIdAndUsesTheProvidedCover() throws Exception {
        var admin = user(member(Role.ADMIN));
        when(videos.find(1)).thenReturn(Optional.of(FILE));
        when(videos.save(any())).thenReturn(SAVED);
        var form = mvc.perform(get(PAGE).param("edit", "1").with(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(form).contains("수정 저장", "movie.mp4", "두 번째");
        mvc.perform(withToken(post(PAGE).with(admin).param("id", "1").param("url", LINK)
                        .param("title", "   바뀐 제목  ").param("thumbnail", "https://example.test/image.jpg")))
                .andExpect(redirectedUrl(PAGE + "?updated&page=0"));
        verify(videos).save(new VideoItem(1, "바뀐 제목", YOUTUBE.link(), "https://example.test/image.jpg"));
    }

    @Test
    void guestsCannotWatchAndOneVideoStillStartsImmediately() throws Exception {
        mvc.perform(get(WATCH).param("embedded", "true"))
                .andExpect(redirectedUrl("/member/login?url=/recommendation"));
        mvc.perform(get(WATCH).param("id", "2").param("page", "1"))
                .andExpect(redirectedUrl("/member/login?url=%2Frecommendation%3Fid%3D2%26page%3D1"));
        verifyNoInteractions(videos);
        var viewer = user(member(Role.USER));
        var empty = mvc.perform(get(WATCH).with(viewer)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(empty).contains("아직 추천 영상이 없어요", "nav-video").doesNotContain("<iframe", "<video");
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(YOUTUBE)));
        var web = mvc.perform(get(WATCH).with(viewer)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(web).containsOnlyOnce("<iframe").contains("autoplay=1&amp;mute=1", "nav-video", "조회수 0회",
                        "enablejsapi=1", "recommendation-views.js")
                .doesNotContain("<video", "video-form");
    }

    @Test
    void savedLinksRespectMembershipEvenAfterRemovalOrPagination() throws Exception {
        var viewer = user(member(Role.USER));
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.findSaved(7L, 2)).thenReturn(Optional.of(YOUTUBE)).thenReturn(Optional.empty());
        mvc.perform(get(WATCH).param("saved", "true").param("id", "2").with(viewer))
                .andExpect(status().isOk()).andExpect(model().attribute("selected", YOUTUBE));
        var html = mvc.perform(get(WATCH).param("saved", "true").param("id", "2").with(viewer))
                .andExpect(status().isOk()).andExpect(model().attributeDoesNotExist("selected"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("나중에 보기 목록에 없는 영상").doesNotContain("<iframe", "<video");
        verify(videos, never()).find(2);
    }

    @Test
    void aGalleryRendersOnlyTheChosenPlayerAndKeepsAppNavigationEmbedded() throws Exception {
        var viewer = user(member(Role.USER));
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(YOUTUBE, FILE), PageRequest.of(0, 2), 3));
        var gallery = mvc.perform(get(WATCH).with(viewer)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(gallery).contains("나의 &lt;영상&gt;", "두 번째", "hqdefault.jpg", "id=2", "id=1", "rel=\"next\"")
                .doesNotContain("<iframe", "<video", "video-form", "나의 <영상>", "recommendation-views.js");
        var app = mvc.perform(get(WATCH).param("embedded", "true").param("id", "1").with(viewer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(app).containsOnlyOnce("<video").contains("movie.mp4", "autoplay", "muted", "controls",
                        "aria-label=\"두 번째\"",
                        "id=2&amp;page=0&amp;embedded=true", "page=1&amp;embedded=true")
                .doesNotContain("<iframe", "nav-video", "video-form");
        var missing = mvc.perform(get(WATCH).param("id", "99").with(viewer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(missing).contains("이미 내려간 영상", "video-card").doesNotContain("<iframe", "<video");
    }

    @Test
    void savingFromTheEmbeddedCatalogRequiresCsrfAndDoesNotAutoplay() throws Exception {
        var viewer = user(member(Role.USER));
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.savedIds(7L, List.of(1))).thenReturn(List.of(1));
        var page = mvc.perform(get(WATCH).param("saved", "true").param("embedded", "true").with(viewer))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(page.getContentAsString()).contains("저장 취소", "saved=true", "data-save-video=\"1\"")
                .doesNotContain("<iframe", "<video", "recommendation-views.js");
        var token = Pattern.compile("name=\"video-csrf\"\\s+content=\"([^\"]+)\"").matcher(page.getContentAsString());
        assertThat(token.find()).isTrue();
        String path = WATCH + "/1/save";
        mvc.perform(post(path).param("saved", "false").with(viewer)).andExpect(status().isForbidden());
        when(videos.setSaved(7L, 1, false)).thenReturn(true);
        mvc.perform(post(path).param("saved", "false").with(viewer).cookie(page.getCookie("VIDEO-VIEW-CSRF"))
                        .header("X-XSRF-TOKEN", token.group(1))).andExpect(status().isNoContent());
        verify(videos, never()).recordView(anyInt(), anyLong());
    }

    @Test
    void viewEventsRequireAnAuthenticatedMemberAndAPlayerToken() throws Exception {
        var viewer = user(member(Role.USER));
        var video = new VideoItem(1, FILE.title(), FILE.link(), null, 1234L);
        when(videos.list(0)).thenReturn(new PageImpl<>(List.of(video)));
        var page = mvc.perform(get(WATCH).with(viewer))
                .andExpect(cookie().exists("VIDEO-VIEW-CSRF")).andReturn().getResponse();
        assertThat(page.getContentAsString()).contains("조회수 1,234회");
        var token = Pattern.compile("name=\"video-csrf\"\\s+content=\"([^\"]+)\"").matcher(page.getContentAsString());
        assertThat(token.find()).isTrue();
        var cookie = page.getCookie("VIDEO-VIEW-CSRF");
        String path = WATCH + "/1/view";
        mvc.perform(post(path).with(viewer)).andExpect(status().isForbidden());
        mvc.perform(post(path).cookie(cookie).header("X-XSRF-TOKEN", token.group(1)))
                .andExpect(status().isUnauthorized());
        verify(videos, never()).recordView(anyInt(), anyLong());

        when(videos.recordView(1, 7L)).thenReturn(Optional.of(1235L));
        mvc.perform(post(path).cookie(cookie).header("X-XSRF-TOKEN", token.group(1)).with(viewer))
                .andExpect(status().isOk()).andExpect(content().string("1235"));
        mvc.perform(post(WATCH + "/99/view").cookie(cookie).header("X-XSRF-TOKEN", token.group(1)).with(viewer))
                .andExpect(status().isNoContent());
    }

    @Test
    void nativeMemberCatalogUsesViewerAndOnlyTheSavedSelection() throws Exception {
        mvc.perform(get(WATCH).param("native", "1")).andExpect(status().isUnauthorized());
        when(videos.saved(7L, 0)).thenReturn(new PageImpl<>(List.of(FILE)));
        when(videos.findSaved(7L, 1)).thenReturn(Optional.of(FILE));
        when(videos.savedIds(7L, List.of(1))).thenReturn(List.of(1));
        mvc.perform(get(WATCH).with(user(member(Role.USER))).param("native", "1")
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
        mvc.perform(get(PAGE).with(user(member(Role.USER))).param("native", "1"))
                .andExpect(status().isForbidden());
        var admin = user(member(Role.ADMIN));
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

    private static VideoItem item(Integer id, String title, String link) {
        return new VideoItem(id, title, VideoLink.parse(link).orElseThrow(), null);
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) throws Exception {
        var page = mvc.perform(get(PAGE).with(user(member(Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("ADMIN-VIDEO-CSRF"))
                .andReturn().getResponse();
        var token = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"").matcher(page.getContentAsString());
        assertThat(token.find()).isTrue();
        return request.cookie(page.getCookie("ADMIN-VIDEO-CSRF")).param("_csrf", token.group(1));
    }

    private Member member(Role role) {
        return Member.builder().id(7L).email("member@example.test").pwd("unused").role(role).build();
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    @Import({RateLimitTestConfig.class, RecommendationSecurityConfig.class, RecommendationController.class,
            MobileRecommendationController.class, RecommendationFacade.class, JwtManager.class})
    static class Config {
        @Bean RecommendationService videos() { return mock(RecommendationService.class); }

        @Bean
        JwtAuthenticationFilter jwtFilter() {
            return JwtFilterFixture.anonymous(mock(JwtCookieService.class));
        }

        @Bean
        ThymeleafViewResolver viewResolver() {
            var templates = new ClassLoaderTemplateResolver();
            templates.setPrefix("templates/");
            templates.setSuffix(".html");
            templates.setCharacterEncoding("UTF-8");

            var engine = new SpringTemplateEngine();
            engine.setTemplateResolver(templates);
            var views = new ThymeleafViewResolver();
            views.setTemplateEngine(engine);
            views.setCharacterEncoding("UTF-8");
            return views;
        }
    }
}

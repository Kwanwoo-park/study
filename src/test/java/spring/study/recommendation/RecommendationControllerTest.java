package spring.study.recommendation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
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
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.component.RefreshTokenRotation;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.recommendation.config.RecommendationSecurityConfig;
import spring.study.recommendation.controller.RecommendationController;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.facade.RecommendationFacade;
import spring.study.recommendation.service.RecommendationService;

import java.util.Optional;

import java.util.regex.Pattern;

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

    @Autowired WebApplicationContext context;
    @Autowired RecommendationService videos;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        reset(videos);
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
        verify(videos, never()).replace(any());
        verify(videos, never()).clear();

        var admin = user(member(Role.ADMIN));
        mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK)))
                .andExpect(redirectedUrl(PAGE + "?saved"));
        verify(videos).replace(VideoLink.parse(LINK).orElseThrow());
        mvc.perform(withToken(post(PAGE + "/remove").with(admin)))
                .andExpect(redirectedUrl(PAGE + "?removed"));
        verify(videos).clear();
    }

    @Test
    void previewAndBadInputLeaveCurrentVideoUntouched() throws Exception {
        var admin = user(member(Role.ADMIN));
        when(videos.current()).thenReturn(VideoLink.parse("https://vimeo.com/123456"));
        var preview = mvc.perform(withToken(post(PAGE).with(admin).param("url", LINK).param("preview", "true")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(preview).contains("아직 저장하지 않았습니다", "youtube-nocookie.com/embed/M7lc1UVf-VE")
                .doesNotContain("autoplay=1", "player.vimeo.com");
        var error = mvc.perform(withToken(post(PAGE).with(admin).param("url", "https://example.test/")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(error).contains("기존 추천은 그대로", "player.vimeo.com/video/123456");
        verify(videos, never()).replace(any());
        verify(videos, never()).clear();
    }

    @Test
    void membersSeeOneMutedPlayerOrAnEmptyState() throws Exception {
        mvc.perform(get(WATCH).param("embedded", "true"))
                .andExpect(redirectedUrl("/member/login?url=/recommendation"));
        verifyNoInteractions(videos);
        var viewer = user(member(Role.USER));
        var empty = mvc.perform(get(WATCH).with(viewer)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(empty).contains("아직 추천 영상이 없어요", "nav-video").doesNotContain("<iframe", "<video");
        when(videos.current()).thenReturn(VideoLink.parse(LINK));
        var web = mvc.perform(get(WATCH).with(viewer)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(web).containsOnlyOnce("<iframe").contains("autoplay=1&amp;mute=1", "nav-video")
                .doesNotContain("<video", "video-form");
        when(videos.current()).thenReturn(VideoLink.parse("https://cdn.example.test/movie.mp4"));
        var app = mvc.perform(get(WATCH).param("embedded", "true").with(viewer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(app).containsOnlyOnce("<video").contains("movie.mp4", "autoplay", "muted", "controls")
                .doesNotContain("<iframe", "nav-video", "video-form");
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
            RecommendationFacade.class, JwtManager.class})
    static class Config {
        @Bean RecommendationService videos() { return mock(RecommendationService.class); }

        @Bean
        SecurityFilterChain viewerSecurity(HttpSecurity http) throws Exception {
            return http.securityMatcher(WATCH).authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
        }

        @Bean
        JwtAuthenticationFilter jwtFilter() {
            return new JwtAuthenticationFilter(mock(JwtTokenProvider.class), mock(MemberService.class),
                    mock(JwtCookieService.class), mock(RefreshTokenService.class), mock(MemberTokenCacheService.class),
                    mock(OnlineUserService.class), mock(RefreshTokenRotation.class));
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

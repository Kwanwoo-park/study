package spring.study.game.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import spring.study.common.component.RateLimitTestConfig;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import spring.study.common.service.OnlineUserService;
import spring.study.game.config.GameSecurityConfig;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.facade.GameScoreFacade;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.component.RefreshTokenRotation;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(GameScoreSecurityTest.Config.class)
@WebAppConfiguration
class GameScoreSecurityTest {
    @Autowired WebApplicationContext context;
    @Autowired GameScoreFacade scores;

    @Test
    void guestsCanReadRanksButOnlyTheAuthenticatedMemberWithCsrfCanSave() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var member = Member.builder().id(42L).email("player@example.test").role(Role.USER).build();
        when(scores.leaderboard("symbols", null)).thenReturn(new GameLeaderboard(List.of(), null));
        when(scores.saveBest("symbols", member, 15)).thenReturn(new GameLeaderboard(List.of(), new GameLeaderboard.PersonalRecord(1, 15)));

        mvc.perform(get("/api/games/symbols/leaderboard")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("personal").doesNotExist());
        mvc.perform(get("/api/games/csrf")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/games/symbols/record").with(user(member)).contentType("application/json").content("{\"score\":15}"))
                .andExpect(status().isForbidden());
        verify(scores, never()).saveBest(any(), any(), any());

        var response = mvc.perform(get("/api/games/csrf").with(user(member))).andExpect(status().isOk()).andReturn().getResponse();
        var token = new ObjectMapper().readTree(response.getContentAsString());
        mvc.perform(put("/api/games/symbols/record").with(user(member)).contentType("application/json").content("{\"score\":15}")
                        .cookie(response.getCookie("GAMES-CSRF"))
                        .header(token.get("headerName").asText(), token.get("token").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("personal.score").value(15));
        verify(scores).saveBest("symbols", member, 15);
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({RateLimitTestConfig.class, GameSecurityConfig.class, GameScoreController.class})
    static class Config {
        @Bean GameScoreFacade scores() { return mock(GameScoreFacade.class); }

        @Bean JwtAuthenticationFilter jwtFilter() {
            return new JwtAuthenticationFilter(mock(JwtTokenProvider.class), mock(MemberService.class), new JwtCookieService(),
                    mock(RefreshTokenService.class), mock(MemberTokenCacheService.class), mock(OnlineUserService.class), mock(RefreshTokenRotation.class));
        }
    }
}

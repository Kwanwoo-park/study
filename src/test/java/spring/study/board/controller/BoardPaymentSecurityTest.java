package spring.study.board.controller;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import spring.study.board.config.BoardPaymentSecurity;
import spring.study.board.dto.BoardPurchaseRequest;
import spring.study.board.facade.BoardPaymentApiFacade;
import spring.study.board.facade.BoardPaymentViewFacade;
import spring.study.common.component.RateLimitTestConfig;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.service.JwtCookieService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.payment.PaymentController;
import spring.study.payment.SplitBillApiFacade;
import spring.study.payment.SupportApiFacade;

import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(BoardPaymentSecurityTest.Config.class)
@WebAppConfiguration
class BoardPaymentSecurityTest {
    @Autowired WebApplicationContext context;
    @Autowired BoardPaymentApiFacade payments;
    @Autowired SupportApiFacade support;
    @Autowired SplitBillApiFacade splits;
    @Autowired ModerationFacade moderation;

    @Test
    void supportAndExpensesRequireTheLoggedInMemberAndTheirOwnCsrfCookie() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        Member me = Member.builder().id(81L).email("support@example.test").role(Role.USER).pwd("unused").build();
        String api = "/api/payments/";
        mvc.perform(get(api + "options")).andExpect(status().isUnauthorized());
        for (String path : java.util.List.of("support", "pay", "settings", "splits", "splits/1/remind", "splits/1/close")) {
            mvc.perform(post(api + path).with(user(me)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(support, splits);
        when(support.options(eq(me), anyString())).thenAnswer(call ->
                new SupportApiFacade.Options(java.util.List.of(), null, call.getArgument(1)));
        MockHttpServletResponse response = mvc.perform(get(api + "options").with(user(me)))
                .andExpect(status().isOk()).andReturn().getResponse();
        String token = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response.getContentAsString()).get("token").asString();
        Cookie cookie = response.getCookie("MEMBER-PAYMENT-CSRF");
        SplitBillApiFacade.Pay pay = new SplitBillApiFacade.Pay(12, "123", java.math.BigDecimal.valueOf(500));
        when(splits.pay(me, pay)).thenReturn(new SplitBillApiFacade.Receipt(7, false));
        mvc.perform(post(api + "pay").with(user(me)).cookie(cookie).header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bill\":12,\"account\":\"123\",\"expectedAmount\":500}")).andExpect(status().isOk());
        verify(splits).pay(me, pay);
        when(moderation.validate(eq("blocked"), eq(me), any())).thenReturn(1);
        mvc.perform(post(api + "support").with(user(me)).cookie(cookie).header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipient\":17,\"message\":\"blocked\",\"amount\":100}")).andExpect(status().isForbidden());
        verify(support, never()).send(any(), any());
    }

    @Test
    void onlyLoggedInBuyerWithTheMatchingTokenMayPay() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        Member buyer = Member.builder().id(5L).email("buyer@example.test").role(Role.USER).pwd("unused").build();
        String path = "/api/board/purchase";
        String request = """
                {"boardId":7,"account":"123","expectedPrice":350}
                """;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user(buyer)).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden());
        verifyNoInteractions(payments);

        when(payments.options(eq(buyer), anyString())).thenAnswer(call ->
                ResponseEntity.ok(Map.of("token", call.getArgument(1, String.class))));
        MockHttpServletResponse response = mvc.perform(get(path).with(user(buyer)))
                .andExpect(status().isOk()).andReturn().getResponse();
        String token = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response.getContentAsString()).get("token").asString();
        Cookie cookie = response.getCookie("BOARD-PAYMENT-CSRF");
        BoardPurchaseRequest purchase = new BoardPurchaseRequest(7L, "123", 350);
        doReturn(ResponseEntity.ok(Map.of("result", 10))).when(payments).purchase(buyer, purchase);
        mvc.perform(post(path).with(user(buyer)).cookie(cookie).header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());
        verify(payments).purchase(buyer, purchase);
    }

    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({RateLimitTestConfig.class, BoardPaymentSecurity.class, BoardPaymentController.class, PaymentController.class, JwtManager.class})
    static class Config {
        @Bean JwtAuthenticationFilter jwt() { return JwtFilterFixture.anonymous(mock(JwtCookieService.class)); }
        @Bean BoardPaymentViewFacade views() { return mock(BoardPaymentViewFacade.class); }
        @Bean BoardPaymentApiFacade payments() { return mock(BoardPaymentApiFacade.class); }
        @Bean SupportApiFacade support() { return mock(SupportApiFacade.class); }
        @Bean SplitBillApiFacade splits() { return mock(SplitBillApiFacade.class); }
        @Bean ModerationFacade moderation() { return mock(ModerationFacade.class); }
    }
}

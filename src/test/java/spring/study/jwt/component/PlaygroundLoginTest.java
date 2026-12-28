package spring.study.jwt.component;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import spring.study.jwt.facade.JwtAuthenticationFacade;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.component.AuthSuccessHandler;
import spring.study.member.service.MemberService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PlaygroundLoginTest {
    @ParameterizedTest
    @CsvSource({
            "playground, /playground",
            ", /board/main",
            "https://example.test/, /board/main"
    })
    void webLoginUsesOnlyTheSavedPlaygroundChoice(String next, String destination) throws Exception {
        JwtCookieService cookies = new JwtCookieService();
        CookieOAuth2AuthorizationRequestComponent requests = new CookieOAuth2AuthorizationRequestComponent(
                JwtFilterFixture.tokens(), cookies);
        MockHttpServletRequest login = new MockHttpServletRequest();
        if (next != null) login.setParameter("next", next);
        MockHttpServletResponse redirect = new MockHttpServletResponse();
        OAuth2AuthorizationRequest oauth = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://example.test/authorize").clientId("client").state("state")
                .redirectUri("https://example.test/callback").build();
        requests.saveAuthorizationRequest(oauth, login, redirect);

        MockHttpServletRequest callback = new MockHttpServletRequest();
        callback.setCookies(redirect.getCookie(JwtCookieService.OAUTH2_REQUEST_COOKIE));
        callback.setParameter("next", "playground");
        MockHttpServletResponse result = new MockHttpServletResponse();
        OAuth2AuthorizationRequest saved = requests.removeAuthorizationRequest(callback, result);
        assertThat(saved.getAuthorizationRequestUri()).isEqualTo(oauth.getAuthorizationRequestUri());
        assertThat(saved.getState()).isEqualTo(oauth.getState());

        MemberService members = mock(MemberService.class);
        org.mockito.Mockito.when(members.findMember("user"))
                .thenReturn(spring.study.member.entity.Member.builder().role(spring.study.member.entity.Role.USER).build());
        AuthSuccessHandler handler = new AuthSuccessHandler(mock(AdminLogin.class), members, mock(JwtAuthenticationFacade.class),
                cookies, mock(MobileOAuthCodeService.class));
        handler.onAuthenticationSuccess(callback, result, new TestingAuthenticationToken("user", null));
        assertThat(result.getRedirectedUrl()).isEqualTo(destination);
    }
}

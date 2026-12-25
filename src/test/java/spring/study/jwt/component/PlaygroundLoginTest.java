package spring.study.jwt.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.jwt.facade.JwtAuthenticationFacade;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.component.AuthSuccessHandler;
import spring.study.member.service.MemberService;

import java.util.UUID;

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
        var provider = new JwtTokenProvider(new ObjectMapper());
        ReflectionTestUtils.setField(provider, "configuredSecret", UUID.randomUUID().toString());
        provider.initializeSecret();
        var cookies = new JwtCookieService();
        var requests = new CookieOAuth2AuthorizationRequestComponent(provider, cookies);
        var login = new MockHttpServletRequest();
        if (next != null) login.setParameter("next", next);
        var redirect = new MockHttpServletResponse();
        var oauth = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://example.test/authorize").clientId("client").state("state")
                .redirectUri("https://example.test/callback").build();
        requests.saveAuthorizationRequest(oauth, login, redirect);

        var callback = new MockHttpServletRequest();
        callback.setCookies(redirect.getCookie(JwtCookieService.OAUTH2_REQUEST_COOKIE));
        callback.setParameter("next", "playground");
        var result = new MockHttpServletResponse();
        var saved = requests.removeAuthorizationRequest(callback, result);
        assertThat(saved.getAuthorizationRequestUri()).isEqualTo(oauth.getAuthorizationRequestUri());
        assertThat(saved.getState()).isEqualTo(oauth.getState());

        var members = mock(MemberService.class);
        org.mockito.Mockito.when(members.findMember("user"))
                .thenReturn(spring.study.member.entity.Member.builder().role(spring.study.member.entity.Role.USER).build());
        var handler = new AuthSuccessHandler(mock(AdminLogin.class), members, mock(JwtAuthenticationFacade.class),
                cookies, mock(MobileOAuthCodeService.class));
        handler.onAuthenticationSuccess(callback, result, new TestingAuthenticationToken("user", null));
        assertThat(result.getRedirectedUrl()).isEqualTo(destination);
    }
}

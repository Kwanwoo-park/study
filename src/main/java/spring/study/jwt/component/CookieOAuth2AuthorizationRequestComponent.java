package spring.study.jwt.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import spring.study.jwt.service.JwtCookieService;

@Component
@RequiredArgsConstructor
public class CookieOAuth2AuthorizationRequestComponent implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    public static final String PLAYGROUND_LOGIN = "playgroundLogin";
    private final JwtTokenProvider tokenProvider;
    private final JwtCookieService cookieService;

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        String cookie = cookieService.read(request, JwtCookieService.OAUTH2_REQUEST_COOKIE);

        return cookie == null ? null : tokenProvider.decodeOAuthRequest(cookie);
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest, HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) {
            cookieService.clearOAuth2Request(response);
            return;
        }

        if ("playground".equals(request.getParameter("next"))) {
            authorizationRequest = OAuth2AuthorizationRequest.from(authorizationRequest)
                    .attributes(attrs -> attrs.put(PLAYGROUND_LOGIN, true))
                    .build();
        }
        cookieService.writeOAuth2Request(response, tokenProvider.encodeOAuthRequest(authorizationRequest));
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        OAuth2AuthorizationRequest authorizationRequest = loadAuthorizationRequest(request);

        cookieService.clearOAuth2Request(response);
        if (authorizationRequest != null && Boolean.TRUE.equals(authorizationRequest.getAttribute(PLAYGROUND_LOGIN))) {
            request.setAttribute(PLAYGROUND_LOGIN, true);
        }

        return authorizationRequest;
    }
}

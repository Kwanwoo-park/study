package spring.study.member.component;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import spring.study.jwt.component.AdminLogin;
import spring.study.member.entity.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import spring.study.jwt.component.CookieOAuth2AuthorizationRequestComponent;
import spring.study.member.entity.Member;
import spring.study.jwt.facade.JwtAuthenticationFacade;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MobileOAuthCodeService;
import spring.study.member.service.MemberService;
import spring.study.common.component.ClientIpResolver;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@RequiredArgsConstructor
@Component
public class AuthSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {
    private final AdminLogin adminLogin;
    private final MemberService memberService;
    private final JwtAuthenticationFacade jwtAuth;
    private final JwtCookieService cookieService;
    private final MobileOAuthCodeService mobileOAuthCodeService;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException, ServletException {
        String email = authentication.getPrincipal() instanceof OAuth2User oauth2User ? oauth2User.getAttribute("email") : authentication.getName();
        Member member = memberService.findMember(email);

        if (member == null || member.isAccessBlocked()) {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            cookieService.clearMobileOAuthMarker(response);
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }

        if (cookieService.isMobileOAuth(request)) {
            String code = mobileOAuthCodeService.create(member);

            cookieService.clearMobileOAuthMarker(response);

            String redirectUrl = UriComponentsBuilder.fromUriString("kwanwooapp://oauth/callback")
                    .queryParam("code", code)
                    .build()
                    .encode()
                    .toUriString();

            getRedirectStrategy().sendRedirect(request, response, redirectUrl);

            return;
        }

        if (member.getRole() == Role.ADMIN) {
            adminLogin.web(member, response);
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            getRedirectStrategy().sendRedirect(request, response, "/member/login/verify");
            return;
        }

        jwtAuth.login(member, request, response, ClientIpResolver.resolve(request));

        super.onAuthenticationSuccess(request, response, authentication);
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response) {
        return Boolean.TRUE.equals(request.getAttribute(CookieOAuth2AuthorizationRequestComponent.PLAYGROUND_LOGIN))
                ? "/playground" : "/board/main";
    }
}

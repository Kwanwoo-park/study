package spring.study.oauth.service;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.entity.Member;
import spring.study.member.repository.MemberRepository;
import spring.study.oauth.dto.OAuthAttributes;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OAuthRateLimitTest {
    @Mock MemberRepository members;
    @Mock ApplicationEventPublisher events;
    @Mock RequestRateLimiter limits;
    @Mock ObjectProvider<HttpServletRequest> current;
    private static final String EMAIL = "user@example.test";

    private CustomOAuth2UserService service() {
        return new CustomOAuth2UserService(members, events, limits, new IpBlockClientAddress(List.of()), current);
    }

    @Test
    void newAccountChecksSignupBeforeInsert() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.6");
        when(current.getObject()).thenReturn(request);
        List<RateLimit.Bucket> budgets = List.of(RateLimit.LOGIN.forSubject(RateLimit.email(EMAIL)),
                RateLimit.SIGNUP.forSubject(RateLimit.ip("192.0.2.6")));
        doThrow(new RateLimitExceeded(900)).when(limits).check(budgets);
        assertThatThrownBy(() -> service().saveMember(OAuthAttributes.builder().email(EMAIL).build()))
                .isInstanceOf(RateLimitExceeded.class);
        verify(members, never()).save(any());
    }

    @Test
    void returningMemberUsesOnlyTheAccountLoginLimit() {
        Member member = Member.builder().id(1L).email(EMAIL).build();
        when(members.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        assertThat(service().saveMember(OAuthAttributes.builder().email(EMAIL).build())).isSameAs(member);
        verify(limits).check(List.of(RateLimit.LOGIN.forSubject(RateLimit.email(EMAIL))));
        verifyNoInteractions(current);
    }

    @Test
    void oidcUsesTheEmailFromTheVerifiedIdentity() {
        ClientRegistration client = ClientRegistration.withRegistrationId("fixture").clientId("local").clientSecret("local")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).scope("openid")
                .redirectUri("https://fixture.test/callback").authorizationUri("https://fixture.test/auth")
                .tokenUri("https://fixture.test/token").build();
        Instant now = Instant.now();
        OidcIdToken id = OidcIdToken.withTokenValue("fixture").issuedAt(now).expiresAt(now.plusSeconds(60))
                .subject("local-member").claim("email", EMAIL).build();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "local", now, now.plusSeconds(60));
        assertThat(service().loadOidcUser(new OidcUserRequest(client, token, id)).getEmail()).isEqualTo(EMAIL);
        verify(limits).check(RateLimit.LOGIN, RateLimit.email(EMAIL));
    }
}

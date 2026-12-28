package spring.study.oauth.service;

import jakarta.transaction.Transactional;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import spring.study.member.entity.Member;
import spring.study.member.dto.MemberChangedEvent;
import spring.study.member.repository.MemberRepository;
import spring.study.oauth.dto.OAuthAttributes;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
@Transactional
@RequiredArgsConstructor
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {
    private final MemberRepository memberRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final RequestRateLimiter limits;
    private final IpBlockClientAddress addresses;
    private final ObjectProvider<HttpServletRequest> currentRequest;

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate = new DefaultOAuth2UserService();
        OAuth2User oAuth2User = delegate.loadUser(userRequest);

        String registrationId = userRequest.getClientRegistration().getRegistrationId();

        String userNameAttributeName = userRequest.getClientRegistration().getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName();

        OAuthAttributes attributes = OAuthAttributes.of(registrationId, userNameAttributeName, oAuth2User.getAttributes());

        Member member = saveMember(attributes);
        return new DefaultOAuth2User(Collections.singleton(new SimpleGrantedAuthority(member.getRole().getValue())), attributes.getAttributes(), attributes.getNameAttributeKey());
    }

    public OidcUser loadOidcUser(OidcUserRequest request) {
        OidcUser user = new OidcUserService().loadUser(request);
        limits.check(RateLimit.LOGIN, RateLimit.email(user.getEmail()));
        return user;
    }

    Member saveMember(OAuthAttributes attributes) {
        Optional<Member> existing = memberRepository.findByEmail(attributes.getEmail());
        RateLimit.Bucket login = RateLimit.LOGIN.forSubject(RateLimit.email(attributes.getEmail()));
        if (existing.isEmpty()) {
            String address = addresses.resolve(currentRequest.getObject());
            limits.check(List.of(login, RateLimit.SIGNUP.forSubject(RateLimit.ip(address))));
            return memberRepository.save(attributes.toEntity());
        }
        limits.check(List.of(login));
        Member member = existing.get();
        member.changeLastLoginTime(LocalDateTime.now());
        eventPublisher.publishEvent(new MemberChangedEvent(member.getId()));
        return member;
    }
}

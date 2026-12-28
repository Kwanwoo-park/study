package spring.study.jwt.service;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.H2JpaTest;
import spring.study.common.service.IpLocationService;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.component.LoginSessions;
import spring.study.jwt.component.RefreshTokenRotation;
import spring.study.jwt.component.SessionRenewal;
import spring.study.jwt.dto.AuthenticationTokens;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.dto.TokenClaims;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.component.PasswordChangeSecurity;
import spring.study.member.service.UserService;
import spring.study.member.repository.MemberRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.entity.TokenName;
import spring.study.jwt.facade.JwtAuthenticationFacade;
import spring.study.jwt.repository.RefreshTokenRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@H2JpaTest
@Import({RefreshTokenService.class, RefreshTokenRotation.class, UserService.class, PasswordChangeSecurity.class})
class RefreshTokenServiceTest {
    @MockitoBean EmailVerificationService verification;
    @MockitoBean BCryptPasswordEncoder encoder;
    @Autowired UserService users;
    @Autowired MemberRepository members;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private RefreshTokenRotation rotation;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private MemberTokenCacheService memberTokenCacheService;

    @MockitoBean
    private IpLocationService ipLocationService;

    @Test
    void repeatedBrowserLoginReplacesOnlyItsTokenAndKeepsOtherDevices() {
        JwtTokenProvider provider = JwtFilterFixture.tokens();
        Member member = member(1L);
        IssuedToken browser = provider.createRefreshToken(member);
        IssuedToken otherDevice = provider.createRefreshToken(member);
        refreshTokenService.save(browser.jti(), member, provider.refreshTokenDuration());
        refreshTokenService.save(otherDevice.jti(), member, provider.refreshTokenDuration());
        JwtCookieService cookies = new JwtCookieService();
        JwtAuthenticationFacade authentication = new JwtAuthenticationFacade(memberService,
                new LoginSessions(provider, memberTokenCacheService, refreshTokenService, cookies));
        String previousToken = browser.value();

        for (int attempt = 0; attempt < 3; attempt++) {
            MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/api/member/login");
            request.setCookies(new Cookie(JwtCookieService.REFRESH_COOKIE, previousToken));
            MockHttpServletResponse response = new MockHttpServletResponse();

            authentication.login(member, request, response, "203.0.113.10");

            String nextToken = response.getCookie(JwtCookieService.REFRESH_COOKIE).getValue();
            assertThat(nextToken).isNotEqualTo(previousToken);
            assertThat(refreshTokenService.isValid(provider.parse(previousToken, TokenName.REFRESH.getValue()).jti(), member.getId())).isFalse();
            assertThat(refreshTokenService.isValid(provider.parse(nextToken, TokenName.REFRESH.getValue()).jti(), member.getId())).isTrue();
            assertThat(refreshTokenService.isValid(otherDevice.jti(), member.getId())).isTrue();
            assertThat(refreshTokenRepository.count()).isEqualTo(2);
            verify(memberTokenCacheService, never()).delete(member.getId());
            previousToken = nextToken;
        }
    }

    @Test
    void refreshBeforeAnOperationThatLogsOutStillRevokesTheRotatedToken() throws Exception {
        JwtTokenProvider provider = JwtFilterFixture.tokens();
        Member member = member(1L);
        ReflectionTestUtils.setField(provider, "refreshTokenDays", 1L);
        IssuedToken refresh = provider.createRefreshToken(member, "browser");
        ReflectionTestUtils.setField(provider, "refreshTokenDays", 14L);
        refreshTokenService.saveSession(refresh.jti(), member, provider.refreshTokenDuration(), null, "browser", "WEB");
        when(memberTokenCacheService.findOrLoad(eq(member.getId()), any(Duration.class)))
                .thenReturn(Optional.of(member));
        JwtCookieService cookies = new JwtCookieService();
        JwtAuthenticationFacade authentication = new JwtAuthenticationFacade(memberService,
                new LoginSessions(provider, memberTokenCacheService, refreshTokenService, cookies));
        JwtAuthenticationFilter filter = JwtFilterFixture.create(provider, memberService, cookies,
                refreshTokenService, memberTokenCacheService, mock(OnlineUserService.class), rotation);
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/api/member/updatePassword/authenticated");
        request.setCookies(new Cookie(JwtCookieService.REFRESH_COOKIE, refresh.value()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        try {
            filter.doFilter(request, response, (req, res) -> {
                assertThat(cookies.currentRefreshToken(request)).isNotEqualTo(refresh.value());
                authentication.logout(request, response);
            });
            assertThat(refreshTokenRepository.count()).isZero();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void onlyOneConcurrentRequestCanReplaceTheSameRefreshToken() throws Exception {
        Member member = member(21L);
        Duration ttl = Duration.ofDays(1);
        refreshTokenService.save("old-token", member, ttl);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = workers.submit(() -> {
                start.await();
                return rotation.rotate("old-token", "first-new-token", member, ttl, null);
            });
            Future<Boolean> second = workers.submit(() -> {
                start.await();
                return rotation.rotate("old-token", "second-new-token", member, ttl, null);
            });
            start.countDown();

            boolean firstWon = first.get(10, TimeUnit.SECONDS);
            boolean secondWon = second.get(10, TimeUnit.SECONDS);
            assertThat(firstWon).isNotEqualTo(secondWon);
            assertThat(refreshTokenService.isValid("old-token", member.getId())).isFalse();
            assertThat(refreshTokenService.isValid("first-new-token", member.getId())).isEqualTo(firstWon);
            assertThat(refreshTokenService.isValid("second-new-token", member.getId())).isEqualTo(secondWon);
        } finally {
            workers.shutdownNow();
            refreshTokenService.revoke(member.getId());
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failureDuringRotationRollsBackDeletionAndReplacement() {
        Member member = member(22L);
        Duration ttl = Duration.ofDays(1);
        refreshTokenService.save("token-to-keep", member, ttl);
        doThrow(new IllegalStateException("cache unavailable")).when(memberTokenCacheService).save(member, ttl);

        try {
            assertThatThrownBy(() -> rotation.rotate("token-to-keep", "replacement", member, ttl, null))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(refreshTokenService.isValid("token-to-keep", member.getId())).isTrue();
            assertThat(refreshTokenService.isValid("replacement", member.getId())).isFalse();
        } finally {
            refreshTokenService.revoke(member.getId());
        }
    }

    @Test
    void managedDeviceKeepsItsIdOnRotationAndRevocationRejectsOnlyItsAccessToken() throws Exception {
        JwtTokenProvider provider = JwtFilterFixture.tokens();
        Member member = member(23L);
        String removed = "00000000-0000-0000-0000-000000000001";
        String retained = "00000000-0000-0000-0000-000000000002";
        Duration ttl = provider.refreshTokenDuration();
        refreshTokenService.saveSession("device-to-revoke", member, ttl, null, removed, "MOBILE");
        refreshTokenService.saveSession("device-to-retain", member, ttl, null, retained, "WEB");
        assertThat(rotation.rotate("device-to-revoke", "rotated-device", member, ttl, null)).isTrue();
        assertThat(refreshTokenService.isSessionValid(removed, member.getId())).isTrue();
        assertThat(refreshTokenService.revokeSession(removed, 999L)).isFalse();
        assertThat(refreshTokenService.revokeSession(removed, member.getId())).isTrue();
        assertThat(refreshTokenService.isValid("rotated-device", member.getId())).isFalse();

        when(memberTokenCacheService.findOrLoad(eq(member.getId()), any(Duration.class))).thenReturn(Optional.of(member));
        JwtAuthenticationFilter filter = JwtFilterFixture.create(provider, memberService, new JwtCookieService(),
                refreshTokenService, memberTokenCacheService, mock(OnlineUserService.class), rotation);
        for (String session : new String[]{removed, retained}) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader("Authorization", "Bearer " + provider.createAccessToken(member, session).value());
            try {
                filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                    boolean authenticated = SecurityContextHolder.getContext().getAuthentication() != null;
                    assertThat(authenticated).isEqualTo(session.equals(retained));
                });
            } finally {
                SecurityContextHolder.clearContext();
            }
        }
    }

    @Test
    void passwordChangeClosesAllSessionsOnlyForThatMember() {
        Member first = members.saveAndFlush(member(null));
        Member other = member(999L);
        Duration ttl = Duration.ofDays(2);
        refreshTokenService.saveSession("first-web", first, ttl, null, "web-session", "WEB");
        refreshTokenService.saveSession("first-app", first, ttl, null, "app-session", "MOBILE");
        refreshTokenService.saveSession("other-web", other, ttl, null, "unrelated", "WEB");
        when(encoder.encode("a different phrase")).thenReturn("new-hash");

        users.updatePwd(first.getId(), "a different phrase");

        verify(verification).clearPasswordProofs(first.getId(), first.getEmail());
        assertThat(first.getPassword()).isEqualTo("new-hash");
        assertThat(refreshTokenService.isSessionValid("web-session", first.getId())).isFalse();
        assertThat(refreshTokenService.isSessionValid("app-session", first.getId())).isFalse();
        assertThat(refreshTokenService.isSessionValid(null, first.getId())).isFalse();
        assertThat(refreshTokenService.isValid("first-app", first.getId())).isFalse();
        assertThat(refreshTokenService.isSessionValid("unrelated", other.getId())).isTrue();
    }

    @Test
    void aReplayedMobileRefreshRevokesOnlyItsDeviceAfterTheConcurrencyWindow() {
        JwtTokenProvider provider = JwtFilterFixture.tokens();
        Member owner = member(41L);
        IssuedToken old = provider.createRefreshToken(owner, "device");
        TokenClaims claims = provider.parse(old.value(), TokenName.REFRESH.getValue());
        Duration ttl = provider.refreshTokenDuration();
        refreshTokenService.saveSession(old.jti(), owner, ttl, null, "device", "MOBILE");
        refreshTokenService.saveSession("other-token", owner, ttl, null, "browser", "WEB");
        SessionRenewal renewal = new SessionRenewal(provider, memberService,
                refreshTokenService, memberTokenCacheService, rotation);
        AuthenticationTokens next = renewal.rotateTokens(owner, claims, null).orElseThrow();
        assertThat(next.refreshToken()).isNotEqualTo(old.value());
        assertThat(refreshTokenService.isValid(old.jti(), owner.getId())).isFalse();
        refreshTokenService.rejectReuse(claims);
        assertThat(refreshTokenService.isSessionValid("device", owner.getId())).isTrue();
        RefreshToken current = refreshTokenRepository.findByMemberIdAndSessionId(owner.getId(), "device").orElseThrow();
        ReflectionTestUtils.setField(current, "lastSeenAt", java.time.Instant.now().minusSeconds(61));
        refreshTokenRepository.flush();
        refreshTokenService.rejectReuse(claims);
        assertThat(refreshTokenService.isSessionValid("device", owner.getId())).isFalse();
        assertThat(refreshTokenService.isSessionValid("browser", owner.getId())).isTrue();
    }

    private Member member(Long id) {
        Member member = Member.builder()
                .id(id)
                .email("user@example.com")
                .pwd("unused")
                .name("user")
                .role(Role.USER)
                .phone("01000000000")
                .birth("20000101")
                .profile("profile.png")
                .build();
        when(memberService.updateLastLoginTime(id)).thenReturn(member);
        return member;
    }
}

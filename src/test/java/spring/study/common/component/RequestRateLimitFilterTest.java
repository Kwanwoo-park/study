package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.exception.RateLimitUnavailable;
import spring.study.member.entity.Member;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static spring.study.common.component.RateLimit.*;

class RequestRateLimitFilterTest {
    private final RequestRateLimiter limiter = mock(RequestRateLimiter.class);
    private final RequestRateLimitFilter filter;

    RequestRateLimitFilterTest() throws IOException {
        filter = new RequestRateLimitFilter(new IpBlockClientAddress(List.of("192.0.2.1")), limiter, new ObjectMapper(),
                new Resource[]{new ClassPathResource("static/js/common/common.js")});
    }

    @Test
    void anonymousMissesHaveASeparateBudgetThatCannotRejectControllersOrPackagedAssets() {
        ResourceHttpRequestHandler fallback = new ResourceHttpRequestHandler();
        MockHttpServletResponse response = new MockHttpServletResponse();
        String address = "192.0.2.12";
        filter.preHandle(request("GET", "/missing-path", address), response, fallback);
        filter.preHandle(request("GET", "/js/common/common.js", address), response, fallback);
        filter.preHandle(request("GET", "/member/login", address), response, new Object());
        try {
            Member user = Member.builder().id(8L).build();
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
            filter.preHandle(request("GET", "/missing-path", address), response, fallback);
        } finally {
            SecurityContextHolder.clearContext();
        }
        verify(limiter).check(UNKNOWN_ROUTE, ip(address));
        verifyNoMoreInteractions(limiter);
    }

    @Test
    void trustedIpLimitRejectsAcrossRoutesBeforeHandler() throws Exception {
        String client = "203.0.113.6";
        String subject = ip(client);
        doThrow(new RateLimitExceeded(42)).when(limiter).check(List.of(GUEST.forSubject(subject)));
        MockHttpServletRequest first = request("POST", "/api/mobile/auth/login", "192.0.2.1");
        first.addHeader("X-Forwarded-For", client);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(first, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(first);

        MockHttpServletRequest next = request("GET", "/board/main", client);
        next.addHeader("X-Forwarded-For", "203.0.113.7");
        MockFilterChain rejected = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(next, response, rejected);
        assertThat(rejected.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("42");
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).get("result").asInt()).isEqualTo(-429);
        assertThat(RateLimitExceeded.isRejection(next, 429)).isTrue();
        verify(limiter).check(List.of(GUEST.forSubject(subject), WRITE.forSubject(subject)));
        verify(limiter).check(List.of(GUEST.forSubject(subject)));
    }

    @Test
    void skipsOnlyAssetReadsAndInternalDispatches() throws Exception {
        String client = "203.0.113.7";
        for (String method : List.of("GET", "HEAD")) {
            MockHttpServletRequest asset = request(method, "/js/common/common.js", client);
            asset.setQueryString("v=2");
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(asset, new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isSameAs(asset);
        }
        for (DispatcherType dispatch : List.of(DispatcherType.FORWARD, DispatcherType.ASYNC, DispatcherType.ERROR)) {
            MockHttpServletRequest internal = request("GET", "/api/notification/stream", client);
            internal.setDispatcherType(dispatch);
            filter.doFilter(internal, new MockHttpServletResponse(), new MockFilterChain());
        }
        verifyNoInteractions(limiter);

        filter.doFilter(request("POST", "/js/common/common.js", client), new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("GET", "/js/missing.js", client), new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(request("GET", "/ws/chat/info", client), new MockHttpServletResponse(), new MockFilterChain());
        verify(limiter, times(3)).check(List.of(GUEST.forSubject(ip(client))));
    }

    @Test
    void counterFailureReturnsServiceUnavailable() throws Exception {
        MockHttpServletRequest request = request("GET", "/api/board/load", "203.0.113.8");
        doThrow(new RateLimitUnavailable(new RedisConnectionFailureException("unavailable"))).when(limiter).check(anyList());
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(RateLimitExceeded.isRejection(request, 429)).isFalse();
    }

    @Test
    void oauthRejectionBeforeMvcSetsTheRetryHeader() throws Exception {
        MockHttpServletRequest callback = request("GET", "/login/oauth2/code/google", "192.0.2.3");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(callback, response, (req, res) -> { throw new RateLimitExceeded(33); });
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("33");
        assertThat(RateLimitExceeded.isRejection(callback, 429)).isTrue();
    }

    @Test
    void chargesMemberOncePerRequestAcrossIps() throws Exception {
        String subject = member(17L);
        Member user = Member.builder().id(17L).build();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
        try {
            for (String address : List.of("192.0.2.8", "192.0.2.9")) {
                MockHttpServletRequest query = request("GET", "/api/board/search", address);
                filter.doFilter(query, new MockHttpServletResponse(), new MockFilterChain());
            }
            verify(limiter, times(2)).check(List.of(MEMBER.forSubject(subject), READ.forSubject(subject), SEARCH.forSubject(subject)));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void classifiesActionsAndStreamConnections() {
        String ip = ip("192.0.2.10");
        for (Map.Entry<String, RateLimit> entry : Map.of(
                "/api/comment", COMMENT, "/api/reply", COMMENT, "/api/member/register", SIGNUP,
                "/api/mail/confirm", SEND_CODE, "/api/appeal/verification/send", SEND_CODE,
                "/api/member/password-verification/send", SEND_CODE).entrySet()) {
            assertThat(HttpRatePolicy.buckets(request("POST", entry.getKey(), "192.0.2.10"), null, "192.0.2.10"))
                    .containsExactly(GUEST.forSubject(ip), WRITE.forSubject(ip), entry.getValue().forSubject(ip));
        }
        MockHttpServletRequest board = request("POST", "/api/board/%77rite", "192.0.2.10");
        board.setContentType("multipart/form-data; boundary=fixture");
        assertThat(HttpRatePolicy.buckets(board, null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), WRITE.forSubject(ip), POST.forSubject(ip), UPLOAD.forSubject(ip));
        UsernamePasswordAuthenticationToken auth = UsernamePasswordAuthenticationToken.authenticated(
                Member.builder().id(9L).build(), null, List.of());
        assertThat(HttpRatePolicy.buckets(request("PATCH", "/api/account/tran", "192.0.2.10"), auth, "192.0.2.10"))
                .contains(WRITE.forSubject(member(9))).doesNotContain(TRANSFER.forSubject(member(9)));
        assertThat(HttpRatePolicy.buckets(request("POST", "/api/payments/splits", "192.0.2.10"), auth, "192.0.2.10"))
                .contains(TRANSFER.forSubject(member(9)));
        assertThat(HttpRatePolicy.buckets(request("PATCH", "/api/account/tran", "192.0.2.10"), null, "192.0.2.10"))
                .contains(TRANSFER.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("POST", "/api/board/purchase", "192.0.2.10"), null, "192.0.2.10"))
                .contains(TRANSFER.forSubject(ip));
        for (String path : java.util.List.of("/api/payments/support", "/api/payments/splits", "/api/payments/pay")) {
            assertThat(HttpRatePolicy.buckets(request("POST", path, "192.0.2.10"), null, "192.0.2.10"))
                    .contains(TRANSFER.forSubject(ip));
        }
        assertThat(HttpRatePolicy.buckets(request("GET", "/api/notification/stream", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), READ.forSubject(ip), SSE_CONNECT.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("POST", "/ws/chat/000/session/xhr_send", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("POST", "/api/chat/message/check", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), READ.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("POST", "/api/chat/message/share-board", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), WRITE.forSubject(ip), WS_MESSAGE.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("DELETE", "/api/favorite/delete", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), WRITE.forSubject(ip));
        assertThat(HttpRatePolicy.buckets(request("GET", "/login/oauth2/code/naver", "192.0.2.10"), null, "192.0.2.10"))
                .containsExactly(GUEST.forSubject(ip), LOGIN.forSubject(ip));
    }

    private MockHttpServletRequest request(String method, String path, String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/study" + path);
        request.setContextPath("/study");
        request.setRemoteAddr(ip);
        return request;
    }
}

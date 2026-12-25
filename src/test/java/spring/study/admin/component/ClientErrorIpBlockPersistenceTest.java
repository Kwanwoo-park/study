package spring.study.admin.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.facade.SystemIncidentFacade;
import spring.study.admin.repository.BlockedIpRepository;
import spring.study.admin.service.IpBlockService;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.component.RequestRateLimitFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:client-error-ip-test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "security.ip-block.trusted-proxies=192.0.2.0/24"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({IpBlockService.class,
        SystemIncidentFacade.class, SystemIncidentService.class, IpBlockClientAddress.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ClientErrorIpBlockPersistenceTest {
    @Autowired IpBlockClientAddress clientAddress;
    @Autowired BlockedIpRepository blocked;
    @Autowired SystemIncidentFacade incidents;
    @Autowired SystemIncidentService incidentService;

    @Test
    void businessValidationStillRecordsIncidentsWithoutBlocking() {
        String address = "203.0.113.182";
        var request = new MockHttpServletRequest("POST", "/validation-fixture");
        request.setRemoteAddr(address);
        var attributes = new org.springframework.web.context.request.ServletRequestAttributes(request);
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(attributes);
        try {
            var response = new spring.study.common.component.GlobalExceptionHandler().handleBadRequest(new IllegalArgumentException("invalid"));
            for (int i = 0; i < 2; i++) incidents.record(request, response.getStatusCode().value(), null);
            assertThat(blocked.existsById(address)).isFalse();
            var records = incidentService.recentPending().stream().filter(row -> "/validation-fixture".equals(row.getRequestPath())).toList();
            assertThat(records).allSatisfy(row -> assertThat(row.getBlockDecision()).contains("제외 (업무 입력값 검증)"));
            assertThat(records.stream().mapToLong(row -> row.getOccurrenceCount()).sum()).isEqualTo(2);
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void unrelatedResponsesFromOneProxyClientAreLoggedWithoutASecondLoginPenalty() {
        for (String path : java.util.List.of("/api/member/login", "/api/mobile/auth/login", "/api/mobile/auth/refresh")) {
            var request = new MockHttpServletRequest(path.equals("/api/member/login") ? "PATCH" : "POST", path);
            request.setRemoteAddr("192.0.2.10");
            request.addHeader("X-Forwarded-For", "203.0.113.30");
            incidents.record(request, path.equals("/api/member/login") ? 400 : 401, null);
        }
        assertThat(blocked.existsById("203.0.113.30")).isFalse();
        assertThat(blocked.existsById("192.0.2.10")).isFalse();
        assertThat(incidentService.recentPending()).filteredOn(row -> "203.0.113.30".equals(row.getRequestIp()))
                .hasSize(3).allSatisfy(row -> assertThat(row.getBlockDecision()).contains("신뢰 프록시 경유", "인증 미확인"));
    }

    @Test
    void rateLimitRejectionsAreLoggedWithoutEscalatingToAPermanentBlock() throws Exception {
        var limiter = mock(RequestRateLimiter.class);
        doThrow(new RateLimitExceeded(12)).when(limiter).check(anyList());
        var filter = new RequestRateLimitFilter(clientAddress, limiter, new ObjectMapper(),
                new Resource[0]);
        String address = "203.0.113.36";
        String path = "/rate-limit-fixture";
        for (int i = 0; i < 2; i++) {
            var request = new MockHttpServletRequest("GET", path);
            request.setRemoteAddr(address);
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(429);
            incidents.record(request, response.getStatus(), null);
        }
        assertThat(incidentService.recentPending()).filteredOn(incident -> path.equals(incident.getRequestPath()))
                .singleElement().satisfies(incident -> assertThat(incident.getOccurrenceCount()).isEqualTo(2));
        var applicationError = new MockHttpServletRequest("POST", "/api/appeal/verification/send");
        applicationError.setRemoteAddr(address);
        incidents.record(applicationError, 429, null);
        assertThat(blocked.existsById(address)).isFalse();
        incidents.record(applicationError, 429, null);
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void retiredLinksAndUnknownPathsNeverBlockOldClients() {
        String address = "203.0.113.72";
        for (String path : new String[]{"/portfolio", "/portfolio/", "/api/portfolio/pdf", "/book-reviews",
                "/book-reviews/42", "/book-reviews/42/edit", "/api/book-reviews", "/api/book-reviews/42"}) {
            var request = new MockHttpServletRequest("GET", "/study" + path);
            request.setContextPath("/study");
            request.setRemoteAddr(address);
            incidents.record(request, 404, null);
        }
        assertThat(incidentService.recentPending()).anyMatch(item -> "/study/api/book-reviews/42".equals(item.getRequestPath())
                && item.getBlockDecision().contains("종료된 기능"));
        var other = new MockHttpServletRequest("GET", "/api/book-reviews/unknown");
        other.setRemoteAddr(address);
        incidents.record(other, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
        incidents.record(other, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void missingAssetsAndDeletedPostsAreLoggedWithoutCountingTowardBlocking() {
        String address = "203.0.113.35";
        for (String path : new String[]{"/img/missing-photo.jpeg", "/api/board/detail"}) {
            var request = new MockHttpServletRequest("GET", path);
            request.setRemoteAddr(address);
            incidents.record(request, 404, null);
        }

        var other = new MockHttpServletRequest("GET", "/unknown-fixture");
        other.setRemoteAddr(address);
        incidents.record(other, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
        assertThat(incidentService.recentPending()).anyMatch(item -> item.getHttpStatus() == 404
                && "/api/board/detail".equals(item.getRequestPath()));
        incidents.record(other, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void authenticatedAdminErrorsAreLoggedButDoNotCountTowardBlockingTheSharedIp() throws Exception {
        var tokens = new JwtTokenProvider(new ObjectMapper());
        ReflectionTestUtils.setField(tokens, "configuredSecret", "admin-incident-test-signing-key-for-jwt");
        ReflectionTestUtils.setField(tokens, "issuer", "study-test");
        ReflectionTestUtils.setField(tokens, "accessTokenMinutes", 15L);
        ReflectionTestUtils.setField(tokens, "refreshTokenDays", 14L);
        ReflectionTestUtils.invokeMethod(tokens, "initializeSecret");
        var admin = Member.builder().id(42L).email("admin@example.test").role(Role.ADMIN).build();
        var members = mock(MemberTokenCacheService.class);
        when(members.findOrLoad(eq(admin.getId()), any(Duration.class))).thenReturn(Optional.of(admin));
        var auth = JwtFilterFixture.bearer(tokens, members);
        String accessToken = tokens.createAccessToken(admin, "test-session").value();
        String address = "203.0.113.33";
        String path = "/missing-admin-fixture";

        var webRequest = new MockHttpServletRequest("GET", path);
        webRequest.setRemoteAddr(address);
        webRequest.setCookies(new Cookie(JwtCookieService.ACCESS_COOKIE, accessToken));
        var mobileRequest = new MockHttpServletRequest("GET", path);
        mobileRequest.setRemoteAddr(address);
        mobileRequest.addHeader("Authorization", "Bearer " + accessToken);
        for (var request : new MockHttpServletRequest[]{webRequest, mobileRequest}) {
            try {
                auth.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
            } finally {
                SecurityContextHolder.clearContext();
            }
            incidents.record(request, 404, null);
        }

        assertThat(incidentService.recentPending()).filteredOn(incident -> path.equals(incident.getRequestPath()))
                .singleElement().satisfies(incident -> {
                    assertThat(incident.getOccurrenceCount()).isEqualTo(2);
                    assertThat(incident.getBlockDecision()).contains("관리자 세션");
                });
        assertThat(blocked.existsById(address)).isFalse();

        var anonymousRequest = new MockHttpServletRequest("GET", "/missing-anonymous-fixture");
        anonymousRequest.setRemoteAddr(address);
        incidents.record(anonymousRequest, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
        incidents.record(anonymousRequest, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void untrustedForwardingAndFakeSessionHeadersCannotChangeTheAuditIdentity() {
        var request = new MockHttpServletRequest("GET", "/unknown-claimed");
        request.setRemoteAddr("203.0.113.31");
        request.addHeader("X-Forwarded-For", "203.0.113.32");
        request.addHeader("Authorization", "Bearer invalid");
        request.addHeader("X-Chat-Platform", "ANDROID");
        incidents.record(request, 404, null);
        assertThat(incidentService.recentPending()).filteredOn(row -> "/unknown-claimed".equals(row.getRequestPath()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getRequestIp()).isEqualTo("203.0.113.31");
                    assertThat(row.getBlockDecision()).contains("전달 헤더 무시", "인증 미확인");
                });
    }

    @Test
    void leavesInternalAddressesAndTrustedProxiesAvailable() {
        for (String address : new String[]{"127.0.0.1", "192.0.2.11", "10.0.0.3"}) {
            var request = new MockHttpServletRequest("GET", "/internal-fixture");
            request.setRemoteAddr(address);
            incidents.record(request, 403, null);
            incidents.record(request, 404, null);
            assertThat(blocked.existsById(address)).isFalse();
        }
    }

    @Test
    void pendingChatReceiptsDoNotBanParticipants() {
        var address = "203.0.113.201";
        var member = Member.builder().id(99L).build();
        var room = new spring.study.chat.entity.ChatRoom();
        room.setRoomId("fixture-room");
        var rooms = mock(spring.study.chat.service.ChatRoomService.class);
        var members = mock(spring.study.chat.service.ChatRoomMemberService.class);
        var messages = mock(spring.study.chat.service.ChatMessageService.class);
        when(rooms.find(room.getRoomId())).thenReturn(room);
        when(members.exist(member, room)).thenReturn(true);
        when(messages.findExisting("fixture-pending")).thenReturn(Optional.empty());
        var chat = new spring.study.chat.facade.ChatFacade(rooms, members, messages, null, null, null, null, null, null, null);
        for (int n = 0; n < 2; ++n) {
            var request = new MockHttpServletRequest("GET", "/api/chat/message/fixture-pending/receipt");
            request.setRemoteAddr(address);
            var previous = RequestContextHolder.getRequestAttributes();
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            try {
                var receipt = chat.messageReceipt(room.getRoomId(), "fixture-pending", member);
                assertThat(receipt.getStatusCode().value()).isEqualTo(404);
                incidents.record(request, receipt.getStatusCode().value(), null);
            } finally {
                RequestContextHolder.setRequestAttributes(previous);
            }
            assertThat(blocked.existsById(address)).isFalse();
        }
        assertThat(incidentService.recentPending()).filteredOn(i -> address.equals(i.getRequestIp()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getOccurrenceCount()).isEqualTo(2);
                    assertThat(row.getBlockDecision()).contains("채팅 메시지 저장 대기");
                });
    }

    @Test
    void conflictsAndUnknownRoutesAreDistinguishedWithoutBlocking() {
        var address = "203.0.113.202";
        var request = new MockHttpServletRequest("PATCH", "/api/memos/1/draft");
        request.setRemoteAddr(address);
        var conflict = new spring.study.common.exception.BusinessStateException("fixture");
        var previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            var response = new spring.study.common.component.GlobalExceptionHandler().handleBusinessState(conflict);
            assertThat(response.getStatusCode().value()).isEqualTo(409);
            incidents.record(request, 409, conflict);
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
        }
        for (String path : java.util.List.of("/not-found-one", "/not-found-two")) {
            assertThat(blocked.existsById(address)).isFalse();
            var unknown = new MockHttpServletRequest("GET", path);
            unknown.setRemoteAddr(address);
            incidents.record(unknown, 404, null);
        }
        assertThat(blocked.existsById(address)).isFalse();
        assertThat(incidentService.recentPending()).filteredOn(i -> address.equals(i.getRequestIp()))
                .hasSize(3).anySatisfy(row -> assertThat(row.getBlockDecision()).contains("메모 동시 편집 충돌"));
    }
}

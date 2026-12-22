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
import spring.study.common.component.BlockedIpMessage;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.IpBlockFilter;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.component.RequestRateLimitFilter;
import spring.study.common.component.TransactionRunner;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
@Import({ClientErrorIpBlocker.class, IpBlockService.class, TransactionRunner.class,
        SystemIncidentFacade.class, SystemIncidentService.class, IpBlockClientAddress.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ClientErrorIpBlockPersistenceTest {
    @Autowired ClientErrorIpBlocker attempts;
    @Autowired IpBlockService blocks;
    @Autowired BlockedIpRepository blocked;
    @Autowired SystemIncidentFacade incidents;
    @Autowired SystemIncidentService incidentService;
    @Autowired IpBlockClientAddress clientAddress;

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
    void secondClientErrorBlocksTheForwardedClientOnSubsequentRequests() throws Exception {
        var request = new MockHttpServletRequest("GET", "/fixture");
        request.setRemoteAddr("192.0.2.10");
        request.addHeader("X-Forwarded-For", "203.0.113.30");

        incidents.record(request, 404, null);
        incidents.record(request, 500, new IllegalStateException("fixture"));
        assertThat(blocked.existsById("203.0.113.30")).isFalse();

        incidents.record(request, 499, null);
        var entry = blocked.findById("203.0.113.30").orElseThrow();
        assertThat(entry.getBlockedByMemberId()).isNull();
        assertThat(entry.getRule()).isEqualTo("REPEATED_4XX");
        assertThat(entry.getRequestPath()).isEqualTo("/fixture");
        assertThat(entry.getHttpStatus()).isEqualTo(499);
        assertThat(blocked.existsById("192.0.2.10")).isFalse();

        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        IpLocationService locations = mock(IpLocationService.class);
        when(locations.findForBlockedClient("203.0.113.30")).thenReturn(IpLocationResponse.unknown());
        new IpBlockFilter(clientAddress, blocks, new ObjectMapper(), new BlockedIpMessage(locations)).doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(chain.getRequest()).isNull();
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
        assertThat(blocked.existsById(address)).isTrue();
    }

    @Test
    void retiredLinksDoNotBlockOldClientsButUnrelatedPathsStillCount() {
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
        assertThat(blocked.existsById(address)).isTrue();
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
        assertThat(blocked.existsById(address)).isTrue();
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
        String accessToken = tokens.createAccessToken(admin).value();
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
                .singleElement().satisfies(incident -> assertThat(incident.getOccurrenceCount()).isEqualTo(2));
        assertThat(blocked.existsById(address)).isFalse();

        var anonymousRequest = new MockHttpServletRequest("GET", "/missing-anonymous-fixture");
        anonymousRequest.setRemoteAddr(address);
        incidents.record(anonymousRequest, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
        incidents.record(anonymousRequest, 404, null);
        assertThat(blocked.existsById(address)).isTrue();
    }

    @Test
    void tracksTheMostRecentErrorWithinARollingTwentyFourHourPeriod() {
        String address = "203.0.113.31";
        Instant first = Instant.parse("2026-12-01T12:00:00Z");
        Instant afterExpiration = first.plus(Duration.ofHours(24)).plusSeconds(1);

        attempts.record(address, first);
        attempts.record(address, afterExpiration);
        assertThat(blocked.existsById(address)).isFalse();

        attempts.record(address, afterExpiration.plus(Duration.ofHours(24)));
        assertThat(blocked.existsById(address)).isTrue();
    }

    @Test
    void simultaneousErrorsAreCountedAndProduceOnePermanentBlock() throws Exception {
        String address = "203.0.113.32";
        Instant occurredAt = Instant.now();
        var workers = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);

        try {
            var first = workers.submit(() -> {
                start.await();
                attempts.record(address, occurredAt);
                return null;
            });
            var second = workers.submit(() -> {
                start.await();
                attempts.record(address, occurredAt);
                return null;
            });
            start.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertThat(blocked.findAllByOrderByBlockedAtDescIpAddressAsc())
                    .filteredOn(block -> block.getIpAddress().equals(address)).hasSize(1);
        } finally {
            workers.shutdownNow();
        }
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
                .extracting(i -> i.getBlockDecision()).containsExactlyInAnyOrder(
                        "현재 제외 (채팅 메시지 저장 대기) · 이전 기준 1회 집계",
                        "현재 제외 (채팅 메시지 저장 대기) · 이전 기준 차단 기준 충족");
    }

    @Test
    void conflictIsLoggedButOnlyUnexpectedRequestsCount() {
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
        var evidence = blocked.findById(address).orElseThrow();
        assertThat(evidence.getRule()).isEqualTo("REPEATED_4XX");
        assertThat(evidence.getFirstErrorPath()).isEqualTo("/not-found-one");
        assertThat(evidence.getRequestPath()).isEqualTo("/not-found-two");
        assertThat(incidentService.recentPending()).filteredOn(i -> address.equals(i.getRequestIp()))
                .extracting(i -> i.getBlockDecision()).containsExactlyInAnyOrder(
                        "현재 제외 (메모 동시 편집 충돌) · 이전 기준 1회 집계",
                        "현재 1회 집계 (차단 대상 4xx) · 이전 기준 차단 기준 충족",
                        "현재 영구 차단 (24시간 내 2회) · 이전 기준 차단 기준 충족");
    }

    @Test
    void excludedEventsDoNotExtendTheRealWindow() {
        String address = "203.0.113.203";
        Instant start = Instant.now().minus(Duration.ofHours(26));
        attempts.record(address, start);
        attempts.evaluate(address, start.plus(Duration.ofHours(23)), "/api/memos/1/draft", 409, "메모 동시 편집 충돌");
        String decision = attempts.evaluate(address, start.plus(Duration.ofHours(25)), "/unknown", 404, null);
        assertThat(decision).contains("현재 1회 집계", "이전 기준 차단 기준 충족");
        assertThat(blocked.existsById(address)).isFalse();
    }
}

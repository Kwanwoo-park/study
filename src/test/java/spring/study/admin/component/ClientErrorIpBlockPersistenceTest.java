package spring.study.admin.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.request.RequestAttributes;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.facade.SystemIncidentFacade;
import spring.study.admin.repository.BlockedIpRepository;
import spring.study.admin.service.IpBlockService;
import spring.study.admin.service.SystemIncidentService;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.facade.ChatApiFacade;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.component.RequestRateLimitFilter;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.component.JwtFilterFixture;
import spring.study.jwt.component.JwtTokenProvider;
import spring.study.jwt.service.JwtCookieService;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntSupplier;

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

    private final GlobalExceptionHandler errors = new GlobalExceptionHandler();

    private void recordResponse(MockHttpServletRequest request, int expected, IntSupplier response) {
        RequestAttributes previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            int status = response.getAsInt();
            assertThat(status).isEqualTo(expected);
            incidents.record(request, status, null);
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
        }
    }

    @Test
    void validationAndEditConflictsAreLoggedWithoutBlocking() {
        String address = "203.0.113.182";
        MockHttpServletRequest invalid = new MockHttpServletRequest("POST", "/validation-fixture");
        invalid.setRemoteAddr(address);
        recordResponse(invalid, 400, () -> errors.handleBadRequest(new IllegalArgumentException("invalid")).getStatusCode().value());
        MockHttpServletRequest draft = new MockHttpServletRequest("PATCH", "/api/memos/1/draft");
        draft.setRemoteAddr(address);
        BusinessStateException conflict = new BusinessStateException("fixture");
        recordResponse(draft, 409, () -> errors.handleBusinessState(conflict).getStatusCode().value());

        assertThat(blocked.existsById(address)).isFalse();
        assertThat(incidentService.recentPending()).filteredOn(row -> address.equals(row.getRequestIp()))
                .hasSize(2).extracting(row -> row.getBlockDecision())
                .anyMatch(reason -> reason.contains("업무 입력값 검증"))
                .anyMatch(reason -> reason.contains("메모 동시 편집 충돌"));
    }

    @Test
    void unrelatedResponsesFromOneProxyClientAreLoggedWithoutASecondLoginPenalty() {
        for (String path : java.util.List.of("/api/member/login", "/api/mobile/auth/login", "/api/mobile/auth/refresh")) {
            MockHttpServletRequest request = new MockHttpServletRequest(path.equals("/api/member/login") ? "PATCH" : "POST", path);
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
        RequestRateLimiter limiter = mock(RequestRateLimiter.class);
        doThrow(new RateLimitExceeded(12)).when(limiter).check(anyList());
        RequestRateLimitFilter filter = new RequestRateLimitFilter(clientAddress, limiter, new ObjectMapper(),
                new Resource[0]);
        String address = "203.0.113.36";
        String path = "/rate-limit-fixture";
        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            request.setRemoteAddr(address);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(429);
            incidents.record(request, response.getStatus(), null);
        }
        assertThat(incidentService.recentPending()).filteredOn(incident -> path.equals(incident.getRequestPath()))
                .singleElement().satisfies(incident -> assertThat(incident.getOccurrenceCount()).isEqualTo(2));
        MockHttpServletRequest applicationError = new MockHttpServletRequest("POST", "/api/appeal/verification/send");
        applicationError.setRemoteAddr(address);
        incidents.record(applicationError, 429, null);
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void missingRoutesRecordTheReasonWithoutBlocking() {
        String address = "203.0.113.72";
        Map<String, String> reasons = Map.of(
                "/portfolio", "종료된 기능",
                "/api/book-reviews/42", "종료된 기능",
                "/img/missing-photo.jpeg", "정적 파일 또는 삭제된 게시글",
                "/api/board/detail", "정적 파일 또는 삭제된 게시글",
                "/api/book-reviews/unknown", "오류 기록만 유지");
        for (String path : reasons.keySet()) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/study" + path);
            request.setContextPath("/study");
            request.setRemoteAddr(address);
            incidents.record(request, 404, null);
        }
        assertThat(incidentService.recentPending()).filteredOn(row -> address.equals(row.getRequestIp()))
                .hasSize(reasons.size()).allSatisfy(row -> {
                    String path = row.getRequestPath().substring("/study".length());
                    assertThat(row.getBlockDecision()).endsWith(reasons.get(path));
                });
        assertThat(blocked.existsById(address)).isFalse();
    }

    @Test
    void authenticatedAdminErrorsAreLoggedButDoNotCountTowardBlockingTheSharedIp() throws Exception {
        JwtTokenProvider tokens = JwtFilterFixture.tokens();
        Member admin = Member.builder().id(42L).email("admin@example.test").role(Role.ADMIN).build();
        MemberTokenCacheService members = mock(MemberTokenCacheService.class);
        when(members.findOrLoad(eq(admin.getId()), any(Duration.class))).thenReturn(Optional.of(admin));
        JwtAuthenticationFilter auth = JwtFilterFixture.bearer(tokens, members);
        String accessToken = JwtFilterFixture.verifiedAdminAccess(tokens, admin);
        String address = "203.0.113.33";
        String path = "/missing-admin-fixture";

        MockHttpServletRequest webRequest = new MockHttpServletRequest("GET", path);
        webRequest.setRemoteAddr(address);
        webRequest.setCookies(new Cookie(JwtCookieService.ACCESS_COOKIE, accessToken));
        MockHttpServletRequest mobileRequest = new MockHttpServletRequest("GET", path);
        mobileRequest.setRemoteAddr(address);
        mobileRequest.addHeader("Authorization", "Bearer " + accessToken);
        for (MockHttpServletRequest request : new MockHttpServletRequest[]{webRequest, mobileRequest}) {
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

        MockHttpServletRequest anonymous = new MockHttpServletRequest("GET", path);
        anonymous.setRemoteAddr(address);
        incidents.record(anonymous, 404, null);
        assertThat(blocked.existsById(address)).isFalse();
        assertThat(incidentService.recentPending()).filteredOn(row -> path.equals(row.getRequestPath())).hasSize(2);
    }

    @Test
    void untrustedForwardingAndFakeSessionHeadersCannotChangeTheAuditIdentity() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/unknown-claimed");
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
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal-fixture");
            request.setRemoteAddr(address);
            incidents.record(request, 403, null);
            incidents.record(request, 404, null);
            assertThat(blocked.existsById(address)).isFalse();
        }
    }

    @Test
    void pendingChatReceiptsDoNotBanParticipants() {
        String address = "203.0.113.201";
        Member member = Member.builder().id(99L).build();
        ChatRoom room = new ChatRoom();
        room.setRoomId("fixture-room");
        ChatRoomService rooms = mock(ChatRoomService.class);
        ChatRoomMemberService members = mock(ChatRoomMemberService.class);
        ChatMessageService messages = mock(ChatMessageService.class);
        when(rooms.find(room.getRoomId())).thenReturn(room);
        when(members.exist(member, room)).thenReturn(true);
        when(messages.findExisting("fixture-pending")).thenReturn(Optional.empty());
        ChatApiFacade chat = new ChatApiFacade(rooms, members, messages, null, null, null, null, null, null, null);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/chat/message/fixture-pending/receipt");
        request.setRemoteAddr(address);
        recordResponse(request, 404, () -> chat.messageReceipt(room.getRoomId(), "fixture-pending", member).getStatusCode().value());
        assertThat(blocked.existsById(address)).isFalse();
        assertThat(incidentService.recentPending()).filteredOn(i -> address.equals(i.getRequestIp()))
                .singleElement().satisfies(row -> assertThat(row.getBlockDecision()).contains("채팅 메시지 저장 대기"));
    }
}

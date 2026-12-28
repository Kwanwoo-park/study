package spring.study.chat.component;

import org.springframework.beans.factory.ObjectProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import spring.study.admin.service.IpBlockService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ChatChannelAuthorizationTest {
    private static final String DESTINATION = "/sub/chat/room/room-1";
    private static final String IP_ADDRESS = "203.0.113.12";
    private final ChatRoomMemberService members = mock(ChatRoomMemberService.class);
    private final IpBlockService blocks = mock(IpBlockService.class);
    private final RequestRateLimiter limits = mock(RequestRateLimiter.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<SimpMessagingTemplate> broker = mock(ObjectProvider.class);
    private final ChatChannelAuthorization authorization =
            new ChatChannelAuthorization(members, new IpBlockClientAddress(List.of()), blocks, null, limits, broker);
    private final Member member = Member.builder().id(1L).email("member@example.test").role(Role.USER).build();

    @BeforeEach
    void allowConnection() {
        when(blocks.permits(IP_ADDRESS)).thenReturn(true);
    }

    @Test
    void deliveryRechecksSubscriberMembership() throws Exception {
        authorization.inbound().preSend(frame(StompCommand.CONNECT, null, member), null);
        Message<?> subscription = frame(StompCommand.SUBSCRIBE, DESTINATION, null);
        assertThatThrownBy(() -> authorization.inbound().preSend(subscription, null)).isInstanceOf(AccessDeniedException.class);

        when(members.canReceive(member.getEmail(), "room-1")).thenReturn(true);
        assertThat(authorization.inbound().preSend(subscription, null)).isSameAs(subscription);
        SimpMessageHeaderAccessor outgoing = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        outgoing.setSessionId("session-1");
        outgoing.setDestination(DESTINATION);
        Message<?> delivery = MessageBuilder.createMessage(new byte[0], outgoing.getMessageHeaders());
        assertThat(authorization.outbound().preSend(delivery, null)).isSameAs(delivery);

        when(members.canReceive(member.getEmail(), "room-1")).thenReturn(false);
        assertThat(authorization.outbound().preSend(delivery, null)).isNull();
    }

    @Test
    void authenticatedClientsSendToApplicationEndpoints() throws Exception {
        assertThatThrownBy(() -> authorization.inbound().preSend(frame(StompCommand.CONNECT, null, null), null))
                .isInstanceOf(AccessDeniedException.class);
        authorization.inbound().preSend(frame(StompCommand.CONNECT, null, member), null);

        Message<?> send = frame(StompCommand.SEND, "/api/chat/message/send", null);
        assertThat(authorization.inbound().preSend(send, null)).isSameAs(send);
        assertThatThrownBy(() -> authorization.inbound().preSend(frame(StompCommand.SEND, DESTINATION, null), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rejectedSendNotifiesOnlyTheSendingSession() throws Exception {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        when(broker.getObject()).thenReturn(template);
        ChannelInterceptor inbound = authorization.inbound();
        inbound.preSend(frame(StompCommand.CONNECT, null, member), null);
        inbound.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/request-limit", null), null);
        verifyNoInteractions(limits);

        doThrow(new RateLimitExceeded(18)).doNothing().when(limits).check(RateLimit.WS_MESSAGE, RateLimit.member(1));
        Message<?> send = frame(StompCommand.SEND, "/api/chat/message/send", null);
        assertThat(inbound.preSend(send, null)).isNull();
        verify(template).convertAndSendToUser(eq(member.getEmail()), eq("/queue/request-limit"),
                eq(Map.of("destination", "/api/chat/message/send", "message", new RateLimitExceeded(18).getMessage(), "retryAfter", "18")),
                argThat((Map<String, Object> headers) -> "session-1".equals(headers.get("simpSessionId"))));
        assertThat(inbound.preSend(send, null)).isSameAs(send);
    }

    @Test
    void blockAppliesToExistingChatSessionSendAndDelivery() throws Exception {
        authorization.inbound().preSend(frame(StompCommand.CONNECT, null, member), null);
        when(members.canReceive(member.getEmail(), "room-1")).thenReturn(true);
        SimpMessageHeaderAccessor outgoing = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        outgoing.setSessionId("session-1");
        outgoing.setDestination(DESTINATION);
        Message<?> delivery = MessageBuilder.createMessage(new byte[0], outgoing.getMessageHeaders());
        assertThat(authorization.outbound().preSend(delivery, null)).isSameAs(delivery);

        when(blocks.permits(IP_ADDRESS)).thenReturn(false);
        assertThat(authorization.outbound().preSend(delivery, null)).isNull();
        assertThatThrownBy(() -> authorization.inbound().preSend(frame(StompCommand.SEND, "/api/chat/message/send", null), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    private Message<?> frame(StompCommand command, String destination, Member principal) throws Exception {
        StompHeaderAccessor headers = StompHeaderAccessor.create(command);
        headers.setSessionId("session-1");
        headers.setDestination(destination);
        if (principal != null) {
            headers.setUser(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr(IP_ADDRESS);
            Map<String, Object> attributes = new HashMap<>();
            authorization.handshake().beforeHandshake(new ServletServerHttpRequest(request), null, null, attributes);
            headers.setSessionAttributes(attributes);
        }
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }
}

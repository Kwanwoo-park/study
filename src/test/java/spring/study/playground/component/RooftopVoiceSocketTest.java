package spring.study.playground.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.facade.AvatarFacade;
import spring.study.playground.service.AvatarService;
import spring.study.playground.service.RooftopHistoryService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RooftopVoiceSocketTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final RooftopRoom room = new RooftopRoom();
    private final RooftopAccess access = mock(RooftopAccess.class);
    private final AvatarService avatars = mock(AvatarService.class);
    private final RooftopHistoryService history = mock(RooftopHistoryService.class);
    private final RequestRateLimiter limits = mock(RequestRateLimiter.class);
    private final RooftopSocket socket = new RooftopSocket(access, room, new RooftopVisits(room, avatars),
            mock(RooftopChat.class), history, mock(AvatarFacade.class), mapper, limits);

    record Visitor(WebSocketSession session, String avatar, List<JsonNode> inbox) {}

    private Visitor enter(long memberId) throws Exception {
        var login = new RooftopAccess.Login(memberId, "device-" + memberId, "127.0.0.1");
        when(access.current(login)).thenReturn(Member.builder().id(memberId).name("옥상 주민").role(Role.USER).build());
        when(avatars.load(memberId)).thenReturn(AvatarProfile.DEFAULT);
        when(history.page(memberId, null)).thenReturn(new RooftopHistoryService.Page(List.of(), null));
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("s" + memberId);
        when(session.getAttributes()).thenReturn(Map.of(RooftopAccess.LOGIN, login));
        when(session.isOpen()).thenReturn(true);
        List<JsonNode> inbox = new ArrayList<>();
        doAnswer(sent -> {
            TextMessage message = sent.getArgument(0);
            inbox.add(mapper.readTree(message.getPayload()));
            return null;
        }).when(session).sendMessage(any());
        socket.afterConnectionEstablished(session);
        String avatar = inbox.get(0).path("data").path("self").asText();
        inbox.clear();
        return new Visitor(session, avatar, inbox);
    }

    private void send(Visitor visitor, Map<String, ?> data) throws Exception {
        socket.handleTextMessage(visitor.session(), new TextMessage(mapper.writeValueAsString(data)));
    }

    @Test
    void voiceSetupTargetsOnePeerAndRetriesAfterRateLimit() throws Exception {
        var caller = enter(1);
        var peer = enter(2);
        var observer = enter(3);
        send(caller, Map.of("type", "voiceJoin", "round", 1));
        send(peer, Map.of("type", "voiceJoin", "round", 1));
        String destination = peer.avatar() + ".1";
        var offer = Map.of("type", "voiceSignal", "round", 1, "to", destination,
                "kind", "offer", "sdp", "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n");
        send(observer, offer);
        assertThat(peer.inbox()).isEmpty();

        doThrow(new RateLimitExceeded(2)).doNothing().when(limits).check(RateLimit.WS_MESSAGE, RateLimit.member(1));
        send(caller, offer);
        assertThat(caller.inbox()).singleElement().satisfies(message -> {
            assertThat(message.path("type").asText()).isEqualTo("voiceRetry");
            assertThat(message.path("data").path("to").asText()).isEqualTo(destination);
        });
        assertThat(peer.inbox()).isEmpty();
        send(caller, offer);
        assertThat(peer.inbox()).singleElement().satisfies(message -> {
            assertThat(message.path("type").asText()).isEqualTo("voiceSignal");
            assertThat(message.path("data").path("from").asText()).isEqualTo(caller.avatar() + ".1");
            assertThat(message.path("data").path("sdp").asText()).isEqualTo(offer.get("sdp"));
        });
        assertThat(observer.inbox()).isEmpty();

        doThrow(new RateLimitExceeded(1)).when(limits).check(RateLimit.WS_MESSAGE, RateLimit.member(2));
        send(peer, Map.of("type", "voiceLeave", "round", 1));
        send(caller, offer);
        assertThat(peer.inbox()).hasSize(1);
        assertThat(room.size()).isEqualTo(3);
    }
}

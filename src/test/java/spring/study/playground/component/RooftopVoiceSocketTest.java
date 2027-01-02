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
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.BattleElement;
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
    private final RooftopRoom room = new RooftopRoom(mock(RooftopJournal.class));
    private final RooftopAccess access = mock(RooftopAccess.class);
    private final AvatarService avatars = mock(AvatarService.class);
    private final RooftopHistoryService history = mock(RooftopHistoryService.class);
    private final RequestRateLimiter limits = mock(RequestRateLimiter.class);
    private final RooftopSocket socket = new RooftopSocket(access, room, new RooftopVisits(room, avatars),
            mock(RooftopChat.class), history, mock(AvatarFacade.class), mapper, limits, mock(RooftopGrowth.class), mock(RooftopResultWriter.class));

    record Visitor(WebSocketSession session, String avatar, List<JsonNode> inbox) {}

    private Visitor enter(long memberId) throws Exception {
        RooftopAccess.Login login = new RooftopAccess.Login(memberId, "device-" + memberId, "127.0.0.1");
        when(access.current(login)).thenReturn(Member.builder().id(memberId).name("옥상 주민").role(Role.USER).build());
        when(avatars.load(memberId)).thenReturn(new AvatarProfile(AvatarLook.DEFAULT, null, null, BattleElement.FIRE));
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
        assertThat(inbox.get(0).at("/data/skills/FIRE/vs/WATER/damage").asInt()).isEqualTo(8);
        assertThat(inbox.get(0).at("/data/state/players/0/element").asText()).isEqualTo("FIRE");
        inbox.clear();
        return new Visitor(session, avatar, inbox);
    }

    private void send(Visitor visitor, Map<String, ?> data) throws Exception {
        socket.handleTextMessage(visitor.session(), new TextMessage(mapper.writeValueAsString(data)));
    }

    private JsonNode latestBattle(Visitor player) {
        return player.inbox().stream().filter(packet -> "battle".equals(packet.path("type").asText()))
                .reduce((previous, latest) -> latest).orElseThrow().get("data");
    }

    @Test
    void voicePeersOnlyReceivePublicPresenceDuringSomeoneElsesBattle() throws Exception {
        Visitor host = enter(1);
        Visitor guest = enter(2);
        Visitor listener = enter(3);
        for (Visitor player : List.of(host, guest, listener)) send(player, Map.of("type", "voiceJoin", "round", 1));
        send(host, Map.of("type", "battle", "action", "challenge", "to", guest.avatar()));
        socket.broadcast();
        String id = latestBattle(guest).get("id").asText();
        assertThat(latestBattle(host).get("phase").asText()).isEqualTo("outgoing");
        assertThat(latestBattle(guest).get("phase").asText()).isEqualTo("incoming");
        send(guest, Map.of("type", "battle", "action", "accept", "id", id));
        socket.broadcast();

        Map<String, Object> move = Map.of("type", "battle", "action", "move", "id", id, "turn", 1, "move", "SHIELD");
        send(listener, move);
        assertThat(listener.inbox().get(listener.inbox().size() - 1).get("type").asText()).isEqualTo("battleError");
        send(host, move);
        socket.broadcast();
        assertThat(latestBattle(host).get("selected").asText()).isEqualTo("SHIELD");
        assertThat(guest.inbox().toString()).doesNotContain("SHIELD");

        send(guest, Map.of("type", "battle", "action", "move", "id", id, "turn", 1, "move", "PULSE"));
        socket.broadcast();
        assertThat(latestBattle(guest).at("/me/hp").asInt()).isEqualTo(88);
        assertThat(latestBattle(host).at("/rival/hp").asInt()).isEqualTo(88);
        assertThat(listener.inbox().toString()).doesNotContain(id, "SHIELD", "PULSE");
        assertThat(room.voiceRoute("s1", 1, listener.avatar() + ".1")).isNotNull();

        socket.afterConnectionClosed(guest.session(), org.springframework.web.socket.CloseStatus.NORMAL);
        socket.broadcast();
        assertThat(latestBattle(host).get("result").asText()).isEqualTo("win");
        assertThat(room.size()).isEqualTo(2);
    }

    @Test
    void voiceOnlyRoomRejectsAdditionalVideoBeforeRelayingToPeer() throws Exception {
        Visitor caller = enter(1);
        Visitor peer = enter(2);
        send(caller, Map.of("type", "voiceJoin", "round", 1));
        send(peer, Map.of("type", "voiceJoin", "round", 1));
        send(caller, Map.of("type", "voiceSignal", "round", 1, "to", peer.avatar() + ".1",
                "kind", "offer", "sdp", "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n"));
        assertThat(peer.inbox()).isEmpty();
        assertThat(caller.inbox()).singleElement().satisfies(message ->
                assertThat(message.path("type").asText()).isEqualTo("voiceError"));
    }

    @Test
    void voiceSetupTargetsOnePeerAndRetriesAfterRateLimit() throws Exception {
        Visitor caller = enter(1);
        Visitor peer = enter(2);
        Visitor observer = enter(3);
        send(caller, Map.of("type", "voiceJoin", "round", 1));
        send(peer, Map.of("type", "voiceJoin", "round", 1));
        String destination = peer.avatar() + ".1";
        Map<String, Object> offer = Map.of("type", "voiceSignal", "round", 1, "to", destination,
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

package spring.study.playground.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import spring.study.admin.dto.IpBlockedEvent;
import spring.study.jwt.dto.DeviceSessionRevoked;
import spring.study.member.dto.MemberChangedEvent;
import spring.study.member.dto.MemberDeletedEvent;
import spring.study.member.entity.Member;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.facade.AvatarFacade;
import spring.study.playground.service.RooftopHistoryService;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.exception.RateLimitExceeded;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

@Component
@RequiredArgsConstructor
@Slf4j
public class RooftopSocket extends TextWebSocketHandler {
    private static final CloseStatus SIGN_IN = new CloseStatus(4003, "Sign in again");
    private static final CloseStatus IP_BLOCKED = new CloseStatus(4004, "IP blocked");
    private static final int ACTION_BYTES = 2048;
    private static final int SIGNAL_BYTES = 32 * 1024;
    private static final Set<String> VOICE_ACTIONS = Set.of("voiceJoin", "voiceLeave", "voiceSignal");
    private static final Set<String> PAUSED_ACTIONS = Set.of("chat", "wear", "savePreset", "lights", "battle");
    private final RooftopAccess access;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private spring.study.studio.ops.Maintenance maintenance;
    private final RooftopRoom room;
    private final RooftopVisits visits;
    private final RooftopChat chat;
    private final RooftopHistoryService history;
    private final AvatarFacade avatars;
    private final ObjectMapper mapper;
    private final RequestRateLimiter limits;
    private final RooftopGrowth growth;
    private final RooftopResultWriter results;
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newScheduledThreadPool(3, task -> {
        Thread thread = new Thread(task, "rooftop");
        thread.setDaemon(true);
        return thread;
    });

    @PostConstruct
    void start() {
        // Movement never waits for the application's scheduled database jobs.
        clock.scheduleWithFixedDelay(this::broadcast, 100, 100, TimeUnit.MILLISECONDS);
        clock.scheduleWithFixedDelay(visits::checkpoint, 3, 3, TimeUnit.SECONDS);
        clock.scheduleWithFixedDelay(this::flushResults, 0, 1, TimeUnit.SECONDS);
        clock.scheduleWithFixedDelay(this::checkConnections, 5, 5, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        clock.shutdownNow();
        clients.values().forEach(client -> close(client, CloseStatus.GOING_AWAY));
        visits.checkpoint();
        flushResults();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        RooftopAccess.Login login = (RooftopAccess.Login) session.getAttributes().get(RooftopAccess.LOGIN);
        Member member = login == null ? null : access.current(login);
        if (member == null) {
            session.close(SIGN_IN);
            return;
        }
        session.setTextMessageSizeLimit(SIGNAL_BYTES);
        Client client = new Client(session, login);
        clients.put(session.getId(), client);
        try {
            RooftopRoom.Admission admission = visits.enter(session.getId(), member.getId(), RooftopAccess.publicName(member));
            send(client, "welcome", admission);
            client.ready = true;
            room.refresh();
            // Live delivery must start before taking the first history snapshot.
            try {
                send(client, "history", history.page(member.getId(), null));
            } catch (DataAccessException unavailable) {
                send(client, "historyError", "대화를 불러오지 못했어요.");
            }
            showProgress(client);
        } catch (RooftopRoom.AdmissionDenied denied) {
            close(client, new CloseStatus(denied.code, denied.getMessage()));
        } catch (RuntimeException | IOException failure) {
            close(client, CloseStatus.SERVER_ERROR);
            throw failure;
        } finally {
            if (!session.isOpen() || clients.get(session.getId()) != client) visits.leave(session.getId());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Client client = clients.get(session.getId());
        if (client == null || !client.ready) return;
        long now = now();
        if (!client.allowFrame(now)) {
            close(client, new CloseStatus(4010, "Too many messages"));
            return;
        }
        String errorType = "error";
        try {
            JsonNode data = mapper.readTree(message.getPayload());
            String type = field(data, "type");
            if (maintenance != null && maintenance.current().active() && PAUSED_ACTIONS.contains(type))
                throw new IllegalStateException("점검 중입니다. 종료 후 다시 시도해 주세요.");
            if (!"voiceSignal".equals(type) && message.getPayloadLength() > ACTION_BYTES) {
                close(client, CloseStatus.TOO_BIG_TO_PROCESS);
                return;
            }
            errorType = switch (type) {
                case "history" -> "historyError";
                case "battle" -> "battleError";
                default -> "error";
            };
            if (VOICE_ACTIONS.contains(type)) {
                handleVoice(client, type, data);
            } else {
                dispatch(client, type, data, now);
            }
        } catch (RateLimitExceeded exceeded) {
            send(client, errorType, exceeded.getMessage());
        } catch (DataAccessException unavailable) {
            send(client, errorType, "요청을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        } catch (JsonProcessingException invalid) {
            send(client, errorType, "요청 형식을 확인해 주세요.");
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            send(client, errorType, invalid.getMessage());
        } catch (ResponseStatusException invalid) {
            send(client, errorType, invalid.getReason() == null ? "요청을 처리하지 못했습니다." : invalid.getReason());
        }
    }

    private void dispatch(Client client, String type, JsonNode data, long now) throws IOException {
        String id = client.socket.getId();
        if (!"ping".equals(type)) limits.check(RateLimit.WS_MESSAGE, RateLimit.member(client.login.memberId()));
        switch (type) {
            case "ping" -> send(client, "pong", true);
            case "move" -> room.move(id, axis(data, "dx"), axis(data, "dz"), now);
            case "wave" -> room.wave(id, now);
            case "gesture" -> room.gesture(id, field(data, "gesture"), now);
            case "sit" -> room.sit(id);
            case "lights" -> room.startLights(id, now);
            case "battle" -> handleBattle(id, data, now);
            case "chat", "wear", "report", "history", "progress", "savePreset" -> handleAction(client, type, data, now);
            default -> throw new IllegalArgumentException("지원하지 않는 동작입니다.");
        }
    }

    private void handleBattle(String connection, JsonNode data, long now) {
        String action = field(data, "action");
        switch (action) {
            case "practice" -> room.startBattle(connection, null, now);
            case "challenge" -> room.startBattle(connection, field(data, "to"), now);
            case "move" -> {
                if (!data.path("turn").isInt()) throw new IllegalArgumentException("턴 번호를 확인해 주세요.");
                room.battleAction(connection, field(data, "id"), action, data.get("turn").intValue(), field(data, "move"), now);
            }
            case "accept", "decline", "cancel", "forfeit" ->
                    room.battleAction(connection, field(data, "id"), action, 0, "", now);
            default -> throw new IllegalArgumentException("배틀 동작을 확인해 주세요.");
        }
    }

    private void handleVoice(Client client, String type, JsonNode data) throws IOException {
        JsonNode value = data.path("round");
        if (!value.isInt() || value.intValue() <= 0) throw new IllegalArgumentException("음성 참여 정보를 확인해 주세요.");
        int round = value.intValue();
        String id = client.socket.getId();
        try {
            limits.check(RateLimit.WS_MESSAGE, RateLimit.member(client.login.memberId()));
            switch (type) {
                case "voiceJoin" -> {
                    if (access.current(client.login) == null) close(client, SIGN_IN);
                    else room.joinVoice(id, round);
                }
                case "voiceLeave" -> room.leaveVoice(id, round);
                case "voiceSignal" -> relayVoice(id, round, data);
            }
        } catch (RateLimitExceeded limited) {
            if (type.equals("voiceLeave")) room.leaveVoice(id, round);
            else send(client, "voiceRetry", Map.of("round", round, "action", type, "to", data.path("to").asText(),
                    "retryAfter", limited.retryAfter()));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            voiceError(client, round, failure.getMessage());
        } catch (DataAccessException unavailable) {
            voiceError(client, round, "음성 채팅에 연결하지 못했어요. 잠시 후 다시 참여해 주세요.");
        }
    }

    private void voiceError(Client client, int round, String message) throws IOException {
        room.leaveVoice(client.socket.getId(), round);
        send(client, "voiceError", Map.of("round", round, "message", message));
    }

    private void relayVoice(String connection, int round, JsonNode data) {
        String to = field(data, "to");
        RooftopRoom.VoiceRoute route = room.voiceRoute(connection, round, to);
        if (route == null) return; // The peer may have left while ICE candidates were being gathered.
        String kind = field(data, "kind");
        String sdp = field(data, "sdp");
        if (!validVoiceSignal(kind, sdp)) {
            throw new IllegalArgumentException("음성 연결 정보를 확인해 주세요.");
        }
        Client peer = clients.get(route.connection());
        if (peer == null || !peer.ready) return;
        try {
            send(peer, "voiceSignal", Map.of("from", route.from(), "to", to, "kind", kind, "sdp", sdp));
        } catch (IOException | IllegalStateException disconnected) {
            close(peer, CloseStatus.SERVER_ERROR);
        }
    }

    private static boolean validVoiceSignal(String kind, String sdp) {
        if (!kind.equals("offer") && !kind.equals("answer")) return false;
        if (sdp.length() > 24 * 1024 || !sdp.startsWith("v=0")) return false;
        List<String> media = sdp.lines().filter(line -> line.startsWith("m=")).limit(2).toList();
        return media.size() == 1 && media.get(0).startsWith("m=audio ");
    }

    private void handleAction(Client client, String type, JsonNode data, long now) throws IOException {
        if (("wear".equals(type) || "report".equals(type)) && !client.allowAction(type, now)) {
            throw new IllegalArgumentException("잠시 후 다시 시도해 주세요.");
        }
        Member member = access.current(client.login);
        if (member == null) {
            close(client, SIGN_IN);
            return;
        }
        String id = client.socket.getId();
        switch (type) {
            case "history" -> send(client, "history", history.page(member.getId(),
                    data.has("before") ? field(data, "before") : null));
            case "chat" -> {
                if (chat.say(id, member, field(data, "text"))) send(client, "sent", true);
                else close(client, SIGN_IN);
            }
            case "progress" -> showProgress(client);
            case "savePreset" -> {
                growth.savePreset(member.getId(), data.path("slot").asInt(), OutfitReader.read(data.path("look")));
                send(client, "presetSaved", growth.progress(member.getId()));
            }
            case "wear" -> wear(client, member.getId(), data);
            case "report" -> {
                chat.report(member, field(data, "id"), field(data, "reason"));
                send(client, "reported", true);
            }
        }
    }

    private void wear(Client client, long memberId, JsonNode data) throws IOException {
        AvatarLook outfit = OutfitReader.read(data.path("look"));
        growth.checkReward(memberId, outfit);
        String name = data.has("characterName") ? field(data, "characterName") : null;
        AvatarProfile avatar = avatars.save(memberId, outfit, name);
        room.customize(client.socket.getId(), avatar);
        if (name == null) send(client, "saved", avatar.look());
        else send(client, "avatarSaved", avatar);
    }

    private static double axis(JsonNode data, String key) {
        JsonNode value = data.path(key);
        if (!value.isNumber() || !Double.isFinite(value.doubleValue()) || Math.abs(value.doubleValue()) > 1) {
            throw new IllegalArgumentException("이동 방향이 올바르지 않습니다.");
        }
        return value.doubleValue();
    }

    private static String field(JsonNode data, String key) {
        if (data == null || !data.path(key).isTextual()) throw new IllegalArgumentException("입력값을 확인해 주세요.");
        return data.path(key).textValue();
    }

    private void showProgress(Client client) {
        try {
            RooftopGrowth.Progress snapshot = growth.progress(client.login.memberId());
            if (snapshot != null) send(client, "progress", snapshot);
        } catch (IOException | RuntimeException failure) {
            log.warn("Unable to refresh rooftop progress", failure);
            try {
                send(client, "progressError", "성장 기록을 불러오지 못했어요.");
            } catch (IOException | IllegalStateException closed) {
                close(client, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private void flushResults() {
        try {
            Set<Long> updated = results.flush(now());
            if (!updated.isEmpty()) {
                clients.values().stream().filter(c -> c.ready && updated.contains(c.login.memberId()))
                        .forEach(this::showProgress);
            }
        } catch (RuntimeException failure) {
            // A failed refresh must not cancel the executor's next scheduled flush.
            log.warn("Unable to flush rooftop results", failure);
        }
    }

    void broadcast() {
        try {
            long now = now();
            broadcastBattles(now);
            RooftopRoom.Frame frame = room.tick(now);
            if (frame == null) return;
            TextMessage message = packet("frame", frame);
            for (Client client : clients.values()) {
                if (!client.ready) continue;
                try {
                    client.socket.sendMessage(message);
                } catch (IOException | RuntimeException failure) {
                    close(client, CloseStatus.SERVER_ERROR);
                }
            }
        } catch (RuntimeException | JsonProcessingException failure) {
            log.error("옥상 상태 전송 실패", failure);
        }
    }

    private void broadcastBattles(long now) {
        for (RooftopRoom.BattleUpdate update : room.battleUpdates(now)) {
            Client client = clients.get(update.connection());
            if (client == null || !client.ready) continue;
            try {
                send(client, "battle", update.view());
            } catch (IOException | IllegalStateException failure) {
                close(client, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private void send(Client client, String type, Object data) throws IOException {
        client.socket.sendMessage(packet(type, data));
    }

    private TextMessage packet(String type, Object data) throws JsonProcessingException {
        return new TextMessage(mapper.writeValueAsString(Map.of("type", type, "data", data)));
    }

    private void checkConnections() {
        for (Client client : clients.values()) {
            if (now() - client.lastSeen > 70_000) close(client, CloseStatus.SESSION_NOT_RELIABLE);
            else revalidate(client);
        }
    }

    private void revalidate(Client client) {
        try {
            Member member = access.current(client.login);
            if (member == null) close(client, SIGN_IN);
            else room.updateDefaultName(client.socket.getId(), RooftopAccess.publicName(member));
        } catch (RuntimeException unavailable) {
            close(client, CloseStatus.SERVER_ERROR);
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void ipBlocked(IpBlockedEvent event) {
        clients.values().stream().filter(c -> c.login.ip().equals(event.address())).forEach(c -> close(c, IP_BLOCKED));
    }

    @org.springframework.context.event.EventListener
    public void remoteClose(spring.study.chat.component.SessionRevocationRelay.RemoteClose event) {
        revoked(new DeviceSessionRevoked(event.sessionId()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void revoked(DeviceSessionRevoked event) {
        clients.values().stream().filter(c -> c.login.device().equals(event.sessionId())).forEach(c -> close(c, SIGN_IN));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void memberChanged(MemberChangedEvent event) {
        clients.values().stream().filter(c -> c.login.memberId() == event.memberId()).forEach(this::revalidate);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void memberDeleted(MemberDeletedEvent event) {
        clients.values().stream().filter(c -> c.login.memberId() == event.memberId()).forEach(c -> close(c, SIGN_IN));
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable error) {
        Client client = clients.get(session.getId());
        if (client != null) close(client, CloseStatus.SERVER_ERROR);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        clients.remove(session.getId());
        visits.leave(session.getId());
    }

    private void close(Client client, CloseStatus status) {
        if (!clients.remove(client.socket.getId(), client)) return;
        client.ready = false;
        visits.leave(client.socket.getId());
        try {
            client.socket.close(status);
        } catch (IOException ignored) {
            // The peer may have already closed the connection.
        }
    }

    private static long now() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    private static class Client {
        final ConcurrentWebSocketSessionDecorator socket;
        final RooftopAccess.Login login;
        final long[] recentFrames = new long[10];
        int next;
        volatile boolean ready;
        volatile long lastSeen = now();
        final Map<String, Long> lastActions = new HashMap<>();

        Client(WebSocketSession session, RooftopAccess.Login login) {
            this.socket = new ConcurrentWebSocketSessionDecorator(session, 1500, 96 * 1024);
            this.login = login;
            java.util.Arrays.fill(recentFrames, lastSeen - 1000);
        }

        synchronized boolean allowFrame(long time) {
            lastSeen = time;
            if (time - recentFrames[next] < 1000) return false;
            recentFrames[next] = time;
            next = (next + 1) % recentFrames.length;
            return true;
        }

        synchronized boolean allowAction(String type, long time) {
            Long last = lastActions.get(type);
            if (last != null && time - last < 900) return false;
            lastActions.put(type, time);
            return true;
        }
    }
}

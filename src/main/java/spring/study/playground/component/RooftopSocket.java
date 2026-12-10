package spring.study.playground.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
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
import spring.study.playground.service.AvatarService;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;

@Component
@RequiredArgsConstructor
@Slf4j
public class RooftopSocket extends TextWebSocketHandler {
    private static final CloseStatus SIGN_IN = new CloseStatus(4003, "Sign in again");
    private static final CloseStatus IP_BLOCKED = new CloseStatus(4004, "IP blocked");
    private final RooftopAccess access;
    private final RooftopRoom room;
    private final RooftopChat chat;
    private final AvatarService avatars;
    private final ObjectMapper mapper;
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newScheduledThreadPool(2, task -> {
        Thread thread = new Thread(task, "rooftop");
        thread.setDaemon(true);
        return thread;
    });

    @PostConstruct
    void start() {
        // Movement never waits for the application's scheduled database jobs.
        clock.scheduleWithFixedDelay(this::broadcast, 100, 100, TimeUnit.MILLISECONDS);
        clock.scheduleWithFixedDelay(this::checkConnections, 5, 5, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        clock.shutdownNow();
        clients.values().forEach(client -> close(client, CloseStatus.GOING_AWAY));
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        var login = (RooftopAccess.Login) session.getAttributes().get(RooftopAccess.LOGIN);
        Member member = login == null ? null : access.current(login);
        if (member == null) {
            session.close(SIGN_IN);
            return;
        }
        session.setTextMessageSizeLimit(2048);
        Client client = new Client(session, login);
        clients.put(session.getId(), client);
        try {
            var admission = room.enter(session.getId(), member.getId(), RooftopAccess.publicName(member), avatars.load(member.getId()));
            send(client, "welcome", admission);
            client.ready = true;
            room.refresh();
        } catch (RooftopRoom.AdmissionDenied denied) {
            close(client, new CloseStatus(denied.code, denied.getMessage()));
        } catch (RuntimeException | IOException failure) {
            close(client, CloseStatus.SERVER_ERROR);
            throw failure;
        } finally {
            if (!session.isOpen() || clients.get(session.getId()) != client) room.leave(session.getId());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        String id = session.getId();
        Client client = clients.get(id);
        if (client == null || !client.ready) return;
        long now = now();
        if (!client.allowFrame(now)) {
            close(client, new CloseStatus(4010, "Too many messages"));
            return;
        }
        try {
            JsonNode data = mapper.readTree(message.getPayload());
            String type = field(data, "type");
            switch (type) {
                case "ping" -> send(client, "pong", true);
                case "move" -> room.move(id, axis(data, "dx"), axis(data, "dz"), now);
                case "wave" -> room.wave(id, now);
                case "sit" -> room.sit(id);
                case "lights" -> room.startLights(id, now);
                case "chat", "wear", "report" -> handleAction(client, type, data, now);
                default -> throw new IllegalArgumentException("지원하지 않는 동작입니다.");
            }
        } catch (JsonProcessingException invalid) {
            send(client, "error", "요청 형식을 확인해 주세요.");
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            send(client, "error", invalid.getMessage());
        } catch (ResponseStatusException invalid) {
            send(client, "error", invalid.getReason() == null ? "요청을 처리하지 못했습니다." : invalid.getReason());
        }
    }

    private void handleAction(Client client, String type, JsonNode data, long now) throws IOException {
        if (!client.allowAction(type, now)) throw new IllegalArgumentException("잠시 후 다시 시도해 주세요.");
        Member member = access.current(client.login);
        if (member == null) {
            close(client, SIGN_IN);
            return;
        }
        String id = client.socket.getId();
        switch (type) {
            case "chat" -> {
                if (chat.say(id, member, field(data, "text"))) send(client, "sent", true);
                else close(client, SIGN_IN);
            }
            case "wear" -> {
                JsonNode look = data.path("look");
                AvatarLook outfit = new AvatarLook(option(look, "skin"), option(look, "hair"), option(look, "hairColor"),
                        option(look, "top"), option(look, "bottom"), option(look, "shoes"), option(look, "accessory"));
                avatars.save(member.getId(), outfit);
                room.wear(id, outfit);
                send(client, "saved", outfit);
            }
            case "report" -> {
                chat.report(id, member, field(data, "id"), field(data, "reason"));
                send(client, "reported", true);
            }
        }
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

    private static int option(JsonNode data, String key) {
        JsonNode value = data.path(key);
        if (!value.isInt()) throw new IllegalArgumentException("옷장의 항목을 모두 선택해 주세요.");
        return value.intValue();
    }

    private void broadcast() {
        try {
            var frame = room.tick(now());
            if (frame == null) return;
            var message = packet("frame", frame);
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
            else room.rename(client.socket.getId(), RooftopAccess.publicName(member));
        } catch (RuntimeException unavailable) {
            close(client, CloseStatus.SERVER_ERROR);
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void ipBlocked(IpBlockedEvent event) {
        clients.values().stream().filter(c -> c.login.ip().equals(event.address())).forEach(c -> close(c, IP_BLOCKED));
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
        room.leave(session.getId());
    }

    private void close(Client client, CloseStatus status) {
        if (!clients.remove(client.socket.getId(), client)) return;
        client.ready = false;
        room.leave(client.socket.getId());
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

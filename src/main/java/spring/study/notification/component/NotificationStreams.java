package spring.study.notification.component;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.admin.service.IpBlockService;
import spring.study.chat.component.SessionRevocationRelay;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.service.EmitterService;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.dto.DeviceSessionRevoked;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class NotificationStreams {
    private static final long RECONNECT_MILLIS = 3000;
    private final EmitterService emitters;
    private final OnlineUserService online;
    private final IpBlockClientAddress clientAddress;
    private final IpBlockService blocks;
    private final RefreshTokenService sessions;
    private final Map<String, LiveStream> streams = new ConcurrentHashMap<>();

    private record LiveStream(String session, SseEmitter emitter) {}

    @TransactionalEventListener
    public void revoked(DeviceSessionRevoked event) {
        closeSession(event.sessionId());
    }

    @EventListener
    public void remote(SessionRevocationRelay.RemoteClose event) {
        closeSession(event.sessionId());
    }

    private void closeSession(String session) {
        streams.values().stream().filter(stream -> stream.session().equals(session))
                .forEach(stream -> stream.emitter().complete());
    }

    public SseEmitter open(Member member, HttpServletRequest request) {
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        if (session == null || session.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        String address = clientAddress.resolve(request);
        Long owner = member.getId();
        String id = owner.toString();
        String emitterId = id + "_" + UUID.randomUUID();
        SseEmitter emitter = emitters.addEmitter(emitterId,
                () -> blocks.permits(address) && sessions.isSessionValid(session, owner));
        online.connectWeb(id);
        streams.put(emitterId, new LiveStream(session, emitter));
        emitter.onCompletion(() -> disconnect(id, emitterId));
        emitter.onTimeout(() -> disconnect(id, emitterId));
        emitter.onError(error -> disconnect(id, emitterId));

        for (NotificationRealtimeEvent cached : emitters.findCachedEvents(id)) {
            if ("READ".equals(cached.readStatus())) continue;
            if (!send(id, emitterId, emitter, notification(emitterId, cached))) return emitter;
        }
        send(id, emitterId, emitter, SseEmitter.event().reconnectTime(RECONNECT_MILLIS).name("connect").data("connected"));
        return emitter;
    }

    void notifyMember(NotificationRealtimeEvent event) {
        String id = event.memberId().toString();
        Map<String, SseEmitter> clients = emitters.findMemberEmitters(id);
        NotificationRealtimeEvent accepted = emitters.saveEventCache(id, event);
        if (accepted == null) return;
        clients.forEach((key, emitter) -> send(id, key, emitter, notification(key, accepted)));
    }

    void read(NotificationReadState read) {
        String id = read.memberId().toString();
        emitters.applyReadState(read).forEach((key, emitter) ->
                send(id, key, emitter, SseEmitter.event().name("notification-read").data(read)));
    }

    private SseEmitter.SseEventBuilder notification(String emitterId, NotificationRealtimeEvent data) {
        return SseEmitter.event().reconnectTime(RECONNECT_MILLIS).id(emitterId).name("notification").data(data);
    }

    private boolean send(String id, String emitterId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
            return true;
        } catch (IOException | IllegalStateException closed) {
            disconnect(id, emitterId);
            return false;
        }
    }

    private void disconnect(String id, String emitterId) {
        // A send failure, timeout and completion can all signal the same closed connection.
        if (streams.remove(emitterId) == null) return;
        emitters.deleteById(emitterId);
        if (emitters.findMemberEmitters(id).isEmpty()) {
            emitters.clearMemberEvents(id);
            online.disconnectWeb(id);
        }
    }
}

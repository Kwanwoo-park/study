package spring.study.chat.component;

import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import spring.study.jwt.repository.RefreshTokenRepository;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.dto.DeviceSessionRevoked;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
@RequiredArgsConstructor
public class DeviceChatSessions {
    private final RefreshTokenRepository tokens;
    private final Map<String, WebSocketSession> connections = new ConcurrentHashMap<>();

    public WebSocketHandler track(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                if (session.getAttributes().containsKey(JwtAuthenticationFilter.SESSION_ID)) {
                    connections.put(session.getId(), session);
                }
                try {
                    super.afterConnectionEstablished(session);
                } catch (Exception failure) {
                    connections.remove(session.getId());
                    throw failure;
                }
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                connections.remove(session.getId());
                super.afterConnectionClosed(session, status);
            }
        };
    }

    @EventListener
    public void remote(SessionRevocationRelay.RemoteClose event) {
        close(new DeviceSessionRevoked(event.sessionId()));
    }

    // Reconcile a snapshot, never connections established after the query started.
    @Scheduled(fixedDelay = 30000)
    public void reconcile() {
        List<WebSocketSession> snapshot = List.copyOf(connections.values());
        for (int start = 0; start < snapshot.size(); start += 256) {
            List<WebSocketSession> batch = snapshot.subList(start, Math.min(start + 256, snapshot.size()));
            List<String> ids = batch.stream().map(this::sessionId).distinct().toList();
            Set<String> active = tokens.liveSessions(ids, Instant.now());
            for (WebSocketSession session : batch) if (!active.contains(sessionId(session))) disconnect(session);
        }
    }

    private String sessionId(WebSocketSession session) {
        return (String) session.getAttributes().get(JwtAuthenticationFilter.SESSION_ID);
    }

    @TransactionalEventListener
    public void close(DeviceSessionRevoked revoked) {
        for (WebSocketSession session : connections.values()) {
            if (revoked.sessionId().equals(sessionId(session))) disconnect(session);
        }
    }

    private void disconnect(WebSocketSession session) {
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Login session revoked"));
            connections.remove(session.getId(), session);
        } catch (IOException failure) {
            log.debug("Could not close revoked chat connection");
        }
    }
}

package spring.study.chat.component;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.dto.DeviceSessionRevoked;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class DeviceChatSessions {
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

    @TransactionalEventListener
    public void close(DeviceSessionRevoked revoked) {
        for (var session : connections.values()) {
            if (!revoked.sessionId().equals(session.getAttributes().get(JwtAuthenticationFilter.SESSION_ID))) continue;
            connections.remove(session.getId(), session);
            try {
                session.close(CloseStatus.POLICY_VIOLATION.withReason("Login session revoked"));
            } catch (IOException failure) {
                log.debug("Could not close revoked chat connection");
            }
        }
    }
}

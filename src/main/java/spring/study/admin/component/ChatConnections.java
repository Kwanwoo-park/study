package spring.study.admin.component;

import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** STOMP sessions on this instance, including SockJS transports. */
@Component
public class ChatConnections {
    private final Set<String> sessions = ConcurrentHashMap.newKeySet();

    @EventListener
    public void connected(SessionConnectedEvent event) {
        String id = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
        if (id != null) sessions.add(id);
    }

    @EventListener
    public void disconnected(SessionDisconnectEvent event) {
        sessions.remove(event.getSessionId());
    }

    public int count() { return sessions.size(); }
}

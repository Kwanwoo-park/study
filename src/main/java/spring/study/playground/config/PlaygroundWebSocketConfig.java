package spring.study.playground.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;
import spring.study.playground.component.RooftopAccess;
import spring.study.playground.component.RooftopSocket;
import spring.study.common.component.SocketConnectionLimit;

import java.util.List;

@Configuration
@EnableWebSocket
public class PlaygroundWebSocketConfig implements WebSocketConfigurer {
    private final RooftopAccess access;
    private final RooftopSocket socket;
    private final SocketConnectionLimit connections;
    private final String[] origins;

    public PlaygroundWebSocketConfig(RooftopAccess access, RooftopSocket socket, SocketConnectionLimit connections,
                                     @Value("${chat.websocket.allowed-origins:}") List<String> origins) {
        this.access = access;
        this.socket = socket;
        this.connections = connections;
        this.origins = origins.stream().map(String::strip)
                .filter(origin -> !origin.isEmpty() && !origin.equals("*") && !origin.equals("null")).toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        WebSocketHandlerRegistration endpoint = registry.addHandler(socket, "/ws/playground").addInterceptors(connections, access);
        if (origins.length > 0) endpoint.setAllowedOrigins(origins);
    }
}

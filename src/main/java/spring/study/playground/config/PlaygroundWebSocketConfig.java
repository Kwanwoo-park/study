package spring.study.playground.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;
import spring.study.playground.component.RooftopAccess;
import spring.study.playground.component.RooftopSocket;

import java.util.List;

@Configuration
@EnableWebSocket
public class PlaygroundWebSocketConfig implements WebSocketConfigurer {
    private final RooftopAccess access;
    private final RooftopSocket socket;
    private final String[] origins;

    public PlaygroundWebSocketConfig(RooftopAccess access, RooftopSocket socket,
                                     @Value("${chat.websocket.allowed-origins:}") List<String> origins) {
        this.access = access;
        this.socket = socket;
        this.origins = origins.stream().map(String::strip)
                .filter(origin -> !origin.isEmpty() && !origin.equals("*") && !origin.equals("null")).toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var endpoint = registry.addHandler(socket, "/ws/playground").addInterceptors(access);
        if (origins.length > 0) endpoint.setAllowedOrigins(origins);
    }
}

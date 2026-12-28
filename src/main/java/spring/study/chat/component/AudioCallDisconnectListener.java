package spring.study.chat.component;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import spring.study.chat.facade.AudioCallApiFacade;

import java.security.Principal;

@Component
@RequiredArgsConstructor
public class AudioCallDisconnectListener {
    private final AudioCallApiFacade audioCallApiFacade;

    @EventListener
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        Principal member = event.getUser();

        if (member != null) {
            audioCallApiFacade.handleDisconnect(member.getName(), event.getSessionId());
        }
    }
}

package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.chat.dto.AudioCallSignalRequest;
import spring.study.chat.facade.AudioCallApiFacade;

import java.security.Principal;

@Controller
@RequiredArgsConstructor
@Slf4j
public class ChatWebSocketApiController {
    private final ChatSendApiFacade chatSendApiFacade;
    private final AudioCallApiFacade audioCallApiFacade;
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatChanges changes;

    @MessageMapping("/chat/message/send")
    public ResponseEntity<?> sendMessage(@RequestBody ChatMessageRequestDto message, Principal principal) {
        if (principal == null) return ResponseEntity.status(401).build();
        message.setEmail(principal.getName());
        ResponseEntity<?> response = chatSendApiFacade.messageSend(message);
        if (changes != null && message.getId() != null && message.getId().length() <= 128)
            changes.emit(principal.getName(),new spring.study.chat.client.ChatChanges.Event(0,message.getRoomId(),
                    response.getStatusCode().is2xxSuccessful() ? "ACK" : "SEND_FAILED",message.getId(),null,true));
        return response;
    }

    @MessageMapping("/audio/signal")
    public void signalAudioCall(@RequestBody AudioCallSignalRequest signal, Principal principal, SimpMessageHeaderAccessor headers) {
        if (principal == null) return;
        audioCallApiFacade.signal(principal.getName(), headers.getSessionId(), signal);
    }
}

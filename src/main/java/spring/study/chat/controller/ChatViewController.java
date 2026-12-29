package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.facade.ChatViewFacade;

@Controller
@RequiredArgsConstructor
@RequestMapping("/chat")
public class ChatViewController {
    private final ChatViewFacade facade;

    @GetMapping("/chatList")
    public String chatList(Model model, @RequestParam(defaultValue = "") String query,
                           @RequestParam(defaultValue = "0") int page) {
        return facade.chatList(model, query, page);
    }

    @GetMapping("/chatRoom")
    public String chatRoom(@RequestParam String roomId,
                           @RequestParam(defaultValue = "false") boolean joinedOnly,
                           @RequestParam(required = false) String messageId,
                           @RequestParam(required = false) String callId, Model model) {
        return facade.chatRoom(roomId, model, joinedOnly || messageId != null || callId != null);
    }

}

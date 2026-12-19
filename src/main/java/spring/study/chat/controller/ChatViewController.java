package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.facade.ChatPageFacade;

@Controller
@RequiredArgsConstructor
@RequestMapping("/chat")
public class ChatViewController {
    private final ChatPageFacade facade;

    @GetMapping("/chatList")
    public String chatList(Model model, @RequestParam(defaultValue = "") String query,
                           @RequestParam(defaultValue = "0") int page) {
        return facade.chatList(model, query, page);
    }

    @GetMapping("/chatRoom")
    public String chatRoom(@RequestParam String roomId, Model model) {
        return facade.chatRoom(roomId, model);
    }

}

package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomImagesResponse;
import spring.study.chat.facade.ChatRoomApiFacade;
import spring.study.common.service.JwtManager;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}")
public class ChatRoomDetailsController {
    private final JwtManager jwtManager;
    private final ChatRoomApiFacade chatRoomFacade;

    @GetMapping("/details")
    public ResponseEntity<ChatRoomDetailsResponse> details(@PathVariable String roomId) {
        return chatRoomFacade.details(roomId, jwtManager.getLoginMember());
    }

    @GetMapping("/images")
    public ResponseEntity<ChatRoomImagesResponse> images(@PathVariable String roomId,
            @RequestParam(required = false) Long cursor) {
        return chatRoomFacade.images(roomId, jwtManager.getLoginMember(), cursor);
    }
}

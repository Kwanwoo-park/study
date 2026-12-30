package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomImagesResponse;
import spring.study.chat.dto.ChatRoomNameRequest;
import spring.study.chat.facade.ChatRoomApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}")
public class ChatRoomDetailsController {
    private final JwtManager jwtManager;
    private final ChatRoomApiFacade chatRoomApiFacade;

    @GetMapping("/details")
    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> details(@PathVariable String roomId) {
        return chatRoomApiFacade.details(roomId, jwtManager.getLoginMember());
    }

    @PutMapping("/alias")
    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> alias(@PathVariable String roomId,
            @RequestBody ChatRoomNameRequest request) {
        return chatRoomApiFacade.alias(roomId, jwtManager.requireMember(), request);
    }

    @PutMapping("/title")
    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> title(@PathVariable String roomId,
            @RequestBody ChatRoomNameRequest request) {
        return chatRoomApiFacade.title(roomId, jwtManager.requireMember(), request);
    }

    @GetMapping("/images")
    public ResponseEntity<ApiResponses.Payload<ChatRoomImagesResponse>> images(@PathVariable String roomId,
            @RequestParam(required = false) Long cursor) {
        return chatRoomApiFacade.images(roomId, jwtManager.getLoginMember(), cursor);
    }
}

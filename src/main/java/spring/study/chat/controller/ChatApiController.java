package spring.study.chat.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.chat.dto.AudioCallPreferenceRequest;
import spring.study.chat.dto.BoardShareRequest;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.ChatMessageDeleteScope;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.AudioCallApiFacade;
import spring.study.chat.facade.ChatApiFacade;
import spring.study.chat.facade.ChatRoomApiFacade;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ModeratedContent;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatApiController {
    private final JwtManager jwtManager;
    private final CommonApiFacade commonApiFacade;
    private final ChatApiFacade chatApiFacade;
    private final ChatRoomApiFacade chatRoomApiFacade;
    private final AudioCallApiFacade audioCallApiFacade;
    private final ModerationFacade moderationFacade;
    private final ChatSendApiFacade chatSendApiFacade;

    @GetMapping("/rooms")
    public ResponseEntity<?> rooms() {
        Member member = jwtManager.requireMember();
        return chatRoomApiFacade.rooms(member);
    }

    @GetMapping("/audio/ice-servers")
    public ResponseEntity<?> getAudioIceServers() {
        Member member = jwtManager.requireMember();
        return audioCallApiFacade.iceServers(member);
    }

    @GetMapping("/audio/preference")
    public ResponseEntity<?> getCallPreference() {
        Member member = jwtManager.requireMember();
        return audioCallApiFacade.preference(member);
    }

    @PatchMapping("/audio/preference")
    public ResponseEntity<?> updateCallPreference(
            @RequestBody AudioCallPreferenceRequest preference
    ) {
        Member member = jwtManager.requireMember();
        return audioCallApiFacade.updatePreference(preference, member);
    }

    @GetMapping("/audio/incoming")
    public ResponseEntity<?> getIncomingAudioCall(@RequestParam(required = false) String roomId) {
        Member member = jwtManager.requireMember();
        return audioCallApiFacade.incoming(roomId, member);
    }

    @PostMapping("/audio/{callId}/reject")
    public ResponseEntity<?> rejectIncomingCall(@PathVariable String callId) {
        Member member = jwtManager.requireMember();
        return audioCallApiFacade.reject(callId, member);
    }

    @GetMapping("/load")
    public ResponseEntity<?> loadChatting(
            @RequestParam String roomId,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "100", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.loadChatting(roomId, member, cursor, limit);
    }

    @GetMapping("/previous/load")
    public ResponseEntity<?> loadPreviousChatting(
            @RequestParam String roomId,
            @RequestParam(required = false) String before,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "100", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        if (before != null) return chatApiFacade.loadBefore(roomId, member, before, limit);
        return chatApiFacade.loadPreviousChatting(roomId, member, cursor, limit);
    }

    @GetMapping("/missed")
    public ResponseEntity<?> loadMissedChatting(@RequestParam String roomId, @RequestParam String after) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.loadMissedChatting(roomId, after, member);
    }

    @GetMapping("/message/{id}/receipt")
    public ResponseEntity<?> messageReceipt(@PathVariable String id, @RequestParam String roomId) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.messageReceipt(roomId, id, member);
    }

    @PostMapping(value = "/message/share-board", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> shareBoard(@Valid @RequestBody BoardShareRequest share) {
        Member member = jwtManager.requireMember();
        return chatSendApiFacade.messageSend(ChatMessageRequestDto.builder()
                .id(share.id().toString()).roomId(share.roomId()).email(member.getEmail())
                .type(MessageType.TALK).sharedBoardId(share.boardId()).build());
    }

    @GetMapping("/message/{id}/reference")
    public ResponseEntity<?> messageReference(@PathVariable String id, @RequestParam String roomId) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.messageReference(roomId, id, member);
    }

    @GetMapping("/messages/search")
    public ResponseEntity<?> search(@RequestParam String roomId, @RequestParam String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.search(roomId, member, query, from, to, page);
    }

    @PostMapping("/createRoom")
    public ResponseEntity<?> createRoom(@RequestParam(defaultValue = "") String name) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.createRoom(name, member);
    }

    @PostMapping("/create")
    public ResponseEntity<?> createRoomByOneToOne(@RequestBody MemberRequestDto memberRequestDto) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.createRoom(memberRequestDto, member);
    }

    @PutMapping("/rooms/{roomId}/membership")
    public ResponseEntity<?> joinRoom(@PathVariable String roomId) {
        Member member = jwtManager.requireMember();
        return chatSendApiFacade.messageSend(ChatMessageRequestDto.builder()
                .type(MessageType.ENTER).roomId(roomId).email(member.getEmail()).build());
    }

    @DeleteMapping("/rooms/{roomId}/membership")
    public ResponseEntity<?> leaveRoom(@PathVariable String roomId) {
        Member member = jwtManager.requireMember();
        return chatSendApiFacade.messageSend(ChatMessageRequestDto.builder()
                .type(MessageType.QUIT).roomId(roomId).email(member.getEmail()).build());
    }

    @GetMapping("/message/check")
    public ResponseEntity<?> messageCheck(@RequestParam String message, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        ResponseEntity<?> rejection = ModeratedContent.CHAT.rejectionFor(
                moderationFacade.validate(message, member, response));
        if (rejection != null) return rejection;

        return ApiResponses.ok(Map.of("result", 1L));
    }

    @PostMapping("/message/check")
    public ResponseEntity<?> messageCheck(@RequestBody ChatMessageRequestDto message, HttpServletResponse response) {
        return messageCheck(message.getMessage(), response);
    }

    @PostMapping("/sendImage")
    public ResponseEntity<?> sendImage(
            @RequestPart List<MultipartFile> file,
            @RequestParam(required = false) String roomId) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.sendImage(file, roomId, member);
    }

    @DeleteMapping("/message/delete")
    public ResponseEntity<?> deleteMessage(@RequestParam String id) {
        Member member = jwtManager.requireMember();
        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout();
            return commonApiFacade.wrongAccess();
        }

        return chatApiFacade.deleteMessage(id, ChatMessageDeleteScope.ALL, member);
    }

    @PatchMapping("/message/{id}")
    public ResponseEntity<?> updateMessage(
            @PathVariable String id,
            @RequestBody ChatMessageRequestDto message,
            HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        chatApiFacade.validateMessageUpdate(id, member);

        ResponseEntity<?> rejection = ModeratedContent.CHAT.rejectionFor(
                moderationFacade.validate(message.getMessage(), member, response));
        if (rejection != null) return rejection;

        return chatApiFacade.updateMessage(id, message, member);
    }

    @DeleteMapping("/message/{id}")
    public ResponseEntity<?> deleteMessage(
            @PathVariable String id,
            @RequestParam(defaultValue = "ME") ChatMessageDeleteScope scope) {
        Member member = jwtManager.requireMember();
        return chatApiFacade.deleteMessage(id, scope, member);
    }

    @PostMapping("/presence/active")
    public ResponseEntity<?> activeRoom(@RequestParam String roomId, @RequestParam(required = false) String through) {
        Member member = jwtManager.requireMember();
        return chatRoomApiFacade.active(roomId, member, through);
    }

    @PostMapping("/presence/inactive")
    public ResponseEntity<?> inactiveRoom(@RequestParam String roomId) {
        Member member = jwtManager.requireMember();
        return chatRoomApiFacade.inactive(roomId, member);
    }
}

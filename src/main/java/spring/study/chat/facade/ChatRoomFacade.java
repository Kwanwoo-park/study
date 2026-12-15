package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomImagesResponse;
import spring.study.chat.dto.MobileChatRoomResponse;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.service.*;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ChatRoomFacade {
    private final ChatRoomService chatRoomService;
    private final ChatRoomMemberService chatRoomMemberService;
    private final ChatMessageImgService imgService;
    private final ChatPresenceService chatPresenceService;
    private final NotificationService notificationService;

    public ResponseEntity<?> rooms(Member member) {
        List<MobileChatRoomResponse> list = chatRoomMemberService.directory(member).stream()
                .map(row -> MobileChatRoomResponse.from(row.room(), row.participants(), row.unreadCount()))
                .toList();
        return ResponseEntity.ok(Map.of("result", 1L, "list", list));
    }

    public ResponseEntity<ChatRoomDetailsResponse> details(String roomId, Member member) {
        ChatRoom room = requireParticipant(roomId, member);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chatRoomMemberService.details(room, member));
    }

    public ResponseEntity<ChatRoomImagesResponse> images(String roomId, Member member, Long cursor) {
        ChatRoom room = requireParticipant(roomId, member);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(imgService.images(room, member, cursor));
    }

    public ResponseEntity<?> active(String roomId, Member member) {
        chatPresenceService.active(roomId, member);
        notificationService.markGroupUrlRead(member, Group.CHAT, roomId);
        ChatRoom room = chatRoomService.find(roomId);

        if (room != null) {
            chatRoomMemberService.markRead(member, room);
        }

        return ResponseEntity.ok(Map.of("result", 1L));
    }

    public ResponseEntity<?> inactive(String roomId, Member member) {
        chatPresenceService.inactive(roomId, member);

        return ResponseEntity.ok(Map.of("result", 1L));
    }

    private ChatRoom requireParticipant(String roomId, Member viewer) {
        if (viewer == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다");

        ChatRoom room = chatRoomService.find(roomId);

        if (room == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다");

        if (!chatRoomMemberService.exist(viewer, room))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "참여 중인 채팅방만 조회할 수 있습니다");

        return room;
    }
}

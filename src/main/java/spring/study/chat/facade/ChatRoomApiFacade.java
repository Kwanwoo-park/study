package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.client.ChatChanges;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomImagesResponse;
import spring.study.chat.dto.ChatRoomNameRequest;
import spring.study.chat.dto.MobileChatRoomResponse;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.preview.ChatLinkPreviews;
import spring.study.chat.service.*;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ChatRoomApiFacade {
    private final ChatRoomService chatRoomService;
    private final ChatRoomMemberService chatRoomMemberService;
    private final ChatMessageImgService imgService;
    private final ChatPresenceService chatPresenceService;
    private final ChatMessageService messages;
    private final NotificationService notificationService;
    private final ChatChanges changes;
    private final ChatLinkPreviews previews;

    public ResponseEntity<?> rooms(Member member) {
        Set<Long> hidden = messages.hiddenPreviews(member);
        List<MobileChatRoomResponse> list = chatRoomMemberService.directory(member).stream()
                .map(row -> MobileChatRoomResponse.from(row, hidden.contains(row.room().getId())))
                .toList();
        return ApiResponses.ok(Map.of("result", 1L, "list", list));
    }

    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> details(String roomId, Member member) {
        ChatRoom room = requireParticipant(roomId, member);

        return ApiResponses.object(chatRoomMemberService.details(room, member));
    }

    public ResponseEntity<?> linkPreviews(String roomId, Member member, List<String> ids) {
        ChatRoom room = requireParticipant(roomId, member);
        if (ids.isEmpty() || ids.size() > 8 || ids.stream().anyMatch(id -> id.isBlank() || id.length() > 255)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메시지를 1~8개 선택해 주세요.");
        }
        // Finish the visibility query before any outbound I/O. Never accept a URL from the caller.
        var sources = messages.linkSources(room, member, ids);
        return ApiResponses.ok(Map.of("list", previews.lookup(sources)));
    }

    @Transactional
    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> alias(
            String roomId, Member member, ChatRoomNameRequest request) {
        String name = request.normalized();
        String alias = name.isEmpty() ? null : name;
        ChatRoom room = chatRoomService.findForUpdate(roomId);
        ChatRoomMember mine = chatRoomMemberService.requireMembership(member, room);
        if (!Objects.equals(mine.getTitleAlias(), alias)) {
            mine.setTitleAlias(alias);
            changes.personal(member, roomId, "ROOM", null);
        }
        return ApiResponses.object(chatRoomMemberService.details(room, member));
    }

    @Transactional
    public ResponseEntity<ApiResponses.Payload<ChatRoomDetailsResponse>> title(
            String roomId, Member member, ChatRoomNameRequest request) {
        String name = request.normalized();
        ChatRoom room = chatRoomService.findForUpdate(roomId);
        chatRoomMemberService.requireMembership(member, room);
        if (!room.canRename(member)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "단체방의 방장과 부방장만 공통 제목을 변경할 수 있습니다.");
        }
        if (!name.equals(room.groupName())) {
            room.renameGroup(name);
            changes.room(room, member, "ROOM", null);
        }
        return ApiResponses.object(chatRoomMemberService.details(room, member));
    }

    public ResponseEntity<ApiResponses.Payload<ChatRoomImagesResponse>> images(String roomId, Member member, Long cursor) {
        ChatRoom room = requireParticipant(roomId, member);

        return ApiResponses.object(imgService.images(room, member, cursor));
    }

    @Transactional
    public ResponseEntity<?> active(String roomId, Member member, String through) {
        ChatRoom room = requireParticipant(roomId, member);
        ChatMessage boundary = through == null || through.isBlank() ? null : messages.findExisting(through)
                .filter(message -> message.getRoom().getId().equals(room.getId())).orElse(null);
        LocalDateTime checkedAt = LocalDateTime.now();
        boolean latest = boundary != null && !messages.hasNewer(room, member, boundary);
        chatPresenceService.active(roomId, member, latest);
        if (boundary != null && chatRoomMemberService.advance(member, room, boundary.getRegisterTime(), boundary.getId())) {
            changes.room(room, member, "READ", boundary.getId());
            // A grouped alert is written just after its message. Bound it to the read request only at the live edge.
            notificationService.markGroupUrlRead(member, Group.CHAT, roomId,
                    latest ? checkedAt : boundary.getRegisterTime());
        }
        return ApiResponses.ok(Map.of("result", 1L));
    }

    public ResponseEntity<?> inactive(String roomId, Member member) {
        chatPresenceService.inactive(roomId, member);

        return ApiResponses.ok(Map.of("result", 1L));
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

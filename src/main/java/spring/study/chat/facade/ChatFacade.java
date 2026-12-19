package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import spring.study.aws.service.ImageS3Service;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageDeleteScope;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.service.*;
import spring.study.common.component.ImageFiles;
import spring.study.common.component.TransactionRunner;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatFacade {
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatChanges changes;

    private static final int CHAT_RECOVERY_PAGE_SIZE = 100;
    private final ChatRoomService roomService;
    private final ChatRoomMemberService roomMemberService;
    private final ChatMessageService messageService;
    private final ChatMessageHiddenService messageHiddenService;
    private final ChatMessageImgService messageImgService;
    private final MemberService memberService;
    private final ImageS3Service imageS3Service;
    private final SimpMessagingTemplate messagingTemplate;
    private final ChatImageUploadService imageUploads;
    private final TransactionRunner transactions;

    public ResponseEntity<?> search(String roomId, Member member, String query, LocalDate from, LocalDate to, int page) {
        ChatRoom room = requireAccessibleRoom(roomId, member);
        String keyword = query.strip();
        if (page < 0 || page > Integer.MAX_VALUE / 50 || keyword.isEmpty() || keyword.length() > 80 || (from != null && to != null && from.isAfter(to))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어 또는 조회 기간을 확인해 주세요");
        }
        var hits = messageService.search(room, member, keyword, from == null ? null : from.atStartOfDay(),
                to == null ? null : to.atTime(LocalTime.MAX), page);
        // Preserve the array response expected by clients that only request the first page.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Has-Next", Boolean.toString(hits.hasNext())).body(hits.getContent());
    }

    private enum HistoryPage { CURRENT, PREVIOUS }

    public ResponseEntity<?> loadChatting(String roomId, Member member, int cursor, int limit) {
        return loadHistory(roomId, member, cursor, limit, HistoryPage.CURRENT, null);
    }

    public ResponseEntity<?> loadPreviousChatting(String roomId, Member member, int cursor, int limit) {
        return loadHistory(roomId, member, cursor, limit, HistoryPage.PREVIOUS, null);
    }

    public ResponseEntity<?> loadBefore(String roomId, Member member, String before, int limit) {
        return loadHistory(roomId, member, 0, limit, HistoryPage.PREVIOUS, before);
    }

    private ResponseEntity<?> loadHistory(String roomId, Member member, int cursor, int limit, HistoryPage page, String before) {
        limit = Math.max(1, Math.min(limit, 100));
        ChatRoom room = roomService.find(roomId);
        if (room == null) {
            return ResponseEntity.badRequest().body(Map.of("result", -10L, "message", "채팅방이 존재하지 않습니다"));
        }
        requireParticipant(room, member);

        // Both endpoints use the repository's descending timestamp and ID order.
        var messages = before == null ? messageService.loadChatting(cursor, limit, room, member)
                : messageService.loadBefore(room, member, before, limit);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("result", room.getId());
        result.put("member", member);
        result.put("message", messages);
        result.put("nextCursor", messages.isEmpty() ? 0 : cursor + 2);
        if (!messages.isEmpty()) {
            var oldest = messages.get(messages.size() - 1);
            result.put("before", oldest.getRegisterTime() + "|" + oldest.getId());
        }
        if (page == HistoryPage.CURRENT) {
            var membership = roomMemberService.find(member, room);
            result.put("lastReadAt", membership == null || membership.getLastReadAt() == null ? "" : membership.getLastReadAt().toString());
            result.put("lastReadId", membership == null ? null : membership.getLastReadId());
            result.put("serverTime", LocalDateTime.now().toString());
        }
        result.put("img", messageImgService.findMessageImg(visibleImageMessages(messages)));
        return ResponseEntity.ok(result);
    }

    public ResponseEntity<?> loadMissedChatting(String roomId, String after, Member member) {
        ChatRoom room = requireAccessibleRoom(roomId, member);
        ChatMessage cursor = messageService.findById(after);
        if (!room.getId().equals(cursor.getRoom().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅 기록을 찾을 수 없습니다");
        }
        List<ChatMessageResponseDto> messages = messageService.loadAfter(room, member, cursor, CHAT_RECOVERY_PAGE_SIZE + 1);
        boolean hasMore = messages.size() > CHAT_RECOVERY_PAGE_SIZE;
        if (hasMore) messages = messages.subList(0, CHAT_RECOVERY_PAGE_SIZE);
        return ResponseEntity.ok(Map.of(
                "message", messages,
                "img", messageImgService.findMessageImg(visibleImageMessages(messages)),
                "hasMore", hasMore
        ));
    }

    public ResponseEntity<?> messageReceipt(String roomId, String id, Member member) {
        ChatRoom room = requireAccessibleRoom(roomId, member);
        ChatMessage saved = messageService.findExisting(id).orElse(null);
        if (saved == null) {
            return spring.study.common.component.BusinessResponse.CHAT_PENDING.expected(ResponseEntity.notFound().build());
        }
        if ((saved.getType() != MessageType.TALK && saved.getType() != MessageType.IMAGE)
                || !room.getId().equals(saved.getRoom().getId())
                || !member.getId().equals(saved.getMember().getId()) || messageHiddenService.existHiddenMessage(saved, member)) {
            return ResponseEntity.notFound().build();
        }
        ChatMessageResponseDto message = new ChatMessageResponseDto(saved);
        if (!visibleImageMessages(List.of(message)).isEmpty()) {
            message.setList(messageImgService.findMessage(id).stream().map(ChatMessageImg::getImgSrc).toList());
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(message);
    }

    public ResponseEntity<?> messageReference(String roomId, String id, Member member) {
        ChatRoom room = requireAccessibleRoom(roomId, member);
        ChatMessage source = messageService.findReference(room, member, id).orElse(null);
        if (source == null) return ResponseEntity.notFound().build();
        ChatMessageResponseDto message = new ChatMessageResponseDto(source);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "message", message, "img", messageImgService.findMessageImg(visibleImageMessages(List.of(message)))));
    }

    private ChatRoom requireAccessibleRoom(String roomId, Member member) {
        ChatRoom room = roomService.find(roomId);
        if (room == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방이 존재하지 않습니다");
        requireParticipant(room, member);
        return room;
    }

    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> createRoom(String name, Member member) {
        ChatRoom room = roomService.createRoom(name, 1L);
        room.setHostId(member.getId());

        roomMemberService.save(member, room);
        if (changes!=null) changes.personal(member,room.getRoomId(),"ROOM",null);

        return ResponseEntity.ok(Map.of(
                "result", room.getId(),
                "roomId", room.getRoomId()
        ));
    }

    public ResponseEntity<?> createRoom(MemberRequestDto dto, Member member) {
        Member peer = memberService.findMember(dto.getEmail());
        if (peer.getId().equals(member.getId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "다른 회원을 선택해 주세요.");
        try {
            return transactions.write(() -> directRoom(member,peer,true));
        } catch (org.springframework.dao.DataIntegrityViolationException conflict) {
            // A concurrent insert may have won the unique key during a rolling deployment.
            return transactions.write(() -> {
                var existing=directRoom(member,peer,false);
                if(existing==null) throw conflict;
                return existing;
            });
        }
    }

    private ResponseEntity<?> directRoom(Member member,Member peer,boolean create) {
        // Take both locks before the first snapshot read, in the same order for A→B and B→A.
        Member first = memberService.findByIdForUpdate(Math.min(member.getId(), peer.getId())).orElseThrow();
        Member second = memberService.findByIdForUpdate(Math.max(member.getId(), peer.getId())).orElseThrow();
        ChatRoom room = roomService.direct(first, second);
        // Recheck after locking the room. Someone may have left since the initial snapshot.
        Set<Long> participants = room == null ? Set.of() : roomMemberService.lockParticipantIds(room);
        if (room != null && room.getDirectPair() == null) {
            if (participants.equals(Set.of(first.getId(), second.getId()))) {
                room.setDirectPair(ChatRoom.pair(first.getId(), second.getId()));
                room.setDirectRoom(true);
            } else {
                room = null;
            }
        }
        if (room == null) {
            if (!create) return null;
            room = roomService.createDirectRoom(first, second);
            roomMemberService.save(first, room);
            roomMemberService.save(second, room);
            if(changes!=null) changes.room(room,member,"ROOM",null);
        } else if (!participants.contains(member.getId())) {
            // Only the person explicitly opening the thread rejoins.
            roomMemberService.save(member,room);
            if(changes!=null) changes.room(room,member,"ROOM",null);
            room.addCount();
        }
        return ResponseEntity.ok(Map.of("result", room.getId(), "room", room));
    }

    public ResponseEntity<?> sendImage(List<MultipartFile> files, String roomId, Member member) {
        if (member.isAccessBlocked()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        Long uploadRoomId = roomId == null ? null : requireAccessibleRoom(roomId, member).getId();
        String problem = switch (ImageFiles.check(files)) {
            case EMPTY -> "이미지 파일이 없습니다";
            case TOO_MANY -> "최대 이미지 갯수를 초과하였습니다";
            case UNSUPPORTED -> "지원하지 않는 파일 포맷입니다";
            case OK -> null;
        };
        if (problem != null) {
            return ResponseEntity.badRequest().body(Map.of("result", -99, "message", problem));
        }

        List<ChatMessageImg> list = new ArrayList<>();
        List<String> objectKeys = new ArrayList<>();
        String messageId = UUID.randomUUID().toString();

        for (int index = 0; index < files.size(); index++) {
            String extension = StringUtils.getFilenameExtension(files.get(index).getOriginalFilename());
            String key = "chat-" + messageId + "-" + index + "." + extension.toLowerCase(Locale.ROOT);
            objectKeys.add(key);
            list.add(ChatMessageImg.builder().imgSrc(imageS3Service.imageUrl(key)).messageId(messageId).build());
        }
        transactions.write(() -> {
            imageUploads.reserve(messageId, member.getId(), uploadRoomId);
            messageImgService.saveAll(list);
            return null;
        });

        try {
            for (int index = 0; index < files.size(); index++) {
                imageS3Service.uploadImageToS3(files.get(index), objectKeys.get(index));
            }
            if (!imageUploads.markReady(messageId)) {
                throw new IllegalStateException("Chat image upload expired before it completed");
            }
            return ResponseEntity.ok(Map.of(
                    "result", 1,
                    "messageId", messageId,
                    "list", list.stream().map(ChatMessageImg::getImgSrc).toList()
            ));
        } catch (Exception e) {
            imageUploads.abandon(messageId);
            log.error("Chat image upload failed", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "result", -1,
                    "message", "오류가 발생하였습니다"
            ));
        }
    }

    public void validateMessageUpdate(String messageId, Member member) {
        ChatMessage originalMessage = messageService.findById(messageId);
        validateParticipant(originalMessage, member);
        messageService.validateOwner(originalMessage, member);
    }

    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> updateMessage(String messageId, ChatMessageRequestDto requestDto, Member member) {
        validateMessageUpdate(messageId, member);
        String content = requestDto.getMessage();
        ChatMessage message = messageService.edit(messageId, content, member);
        ChatMessageEventDto event = ChatMessageEventDto.updated(message);

        updateRoomSummary(message.getRoom());
        if (changes != null) changes.room(message.getRoom(), member, "UPDATED", messageId);
        broadcast(event);

        return ResponseEntity.ok(Map.of(
                "result", messageId,
                "event", event
        ));
    }

    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> deleteMessage(String messageId, ChatMessageDeleteScope scope, Member member) {
        ChatMessage message = messageService.findById(messageId);
        validateParticipant(message, member);

        if (scope == ChatMessageDeleteScope.ME) {
            messageHiddenService.hideForMember(message, member);
            if (changes != null) changes.personal(member,message.getRoom().getRoomId(),"HIDDEN",messageId);

            return ResponseEntity.ok(Map.of(
                    "result", messageId,
                    "scope", scope
            ));
        }

        ChatMessage deletedMessage = messageService.deleteForAll(messageId, member);
        ChatMessageEventDto event = ChatMessageEventDto.deletedForAll(deletedMessage);

        updateRoomSummary(deletedMessage.getRoom());
        if (changes != null) changes.room(deletedMessage.getRoom(), member, "DELETED_FOR_ALL",messageId);
        broadcast(event);

        return ResponseEntity.ok(Map.of(
                "result", messageId,
                "scope", scope,
                "event", event
        ));
    }

    private void requireParticipant(ChatRoom room, Member member) {
        if (!roomMemberService.exist(member, room)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "참여 중인 채팅방만 조회할 수 있습니다");
        }
    }

    private List<ChatMessageResponseDto> visibleImageMessages(List<ChatMessageResponseDto> messages) {
        return messages.stream()
                .filter(item -> item.getType().equals(MessageType.IMAGE))
                .filter(item -> item.getStatus() != ChatMessageStatus.DELETED_FOR_ALL)
                .toList();
    }

    private void validateParticipant(ChatMessage message, Member member) {
        if (!roomMemberService.exist(member, message.getRoom()) && member.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "채팅방 참여자만 메시지를 삭제할 수 있습니다.");
        }
    }

    private void updateRoomSummary(ChatRoom room) {
        messageService.findLatestVisible(room).ifPresentOrElse(
                latest -> {
                    roomService.updateLastMessage(room.getRoomId(), latest.getMessage());
                    roomService.updateLastTime(room.getRoomId(), latest.getRegisterTime());
                },
                () -> roomService.updateLastMessage(room.getRoomId(), "")
        );
    }

    private void broadcast(ChatMessageEventDto event) {
        messagingTemplate.convertAndSend("/sub/chat/room/" + event.roomId(), event);
    }

}

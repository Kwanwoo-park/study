package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.service.BoardService;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.ChatImageUpload;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.entity.MessageType;
import spring.study.chat.service.ChatMessageImgService;
import spring.study.chat.service.ChatImageUploadService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatPresenceService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.kafka.component.MessageProducer;
import spring.study.activity.Activity;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatSendApiFacade {
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatChanges changes;

    private static final String PHOTO_UNAVAILABLE = "사용할 수 있는 사진을 찾을 수 없습니다";

    private final ChatRoomService roomService;
    private final ChatRoomMemberService roomMemberService;
    private final ChatMessageService messageService;
    private final ChatMessageImgService chatMessageImgService;
    private final ImageS3Service imageS3Service;
    private final MemberService memberService;
    private final ChatPresenceService chatPresenceService;
    private final NotificationService notificationService;
    private final MessageProducer producer;
    private final TransactionRunner transactions;
    private final ModerationPolicy moderation;
    private final ChatImageUploadService uploads;
    private final BoardService boards;

    @Transactional
    public void inviteToRooftop(Member owner, String roomId) {
        roomMemberService.requireMembership(owner, roomService.findForUpdate(roomId));
        sendText(owner, roomId, UUID.randomUUID().toString(), "옥상 놀이터에 초대합니다.\n/playground",
                "초대 메시지를 보낼 수 없습니다.");
    }

    @Transactional
    public void readNotification(Member owner, long id) {
        Notification alert = notificationService.lockUnread(owner, id, Group.CHAT);
        ChatRoom room = roomService.find(alert.getUrl());
        if (room == null || !roomMemberService.exist(owner,room)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        messageService.findReference(room,owner,alert.getTargetId()).ifPresent(message -> {
            if (roomMemberService.advance(owner, room, message.getRegisterTime(), message.getId()) && changes != null)
                changes.room(room,owner,"READ",message.getId());
        });
        notificationService.updateRead(alert);
    }

    @Transactional
    public void replyToNotification(Member owner, long id, String key, String text) {
        Notification alert = notificationService.lockUnread(owner, id, Group.CHAT);
        if (key == null || !key.matches("[a-f0-9-]{36}")) {
            throw new IllegalArgumentException("전송 식별자를 확인해 주세요.");
        }
        sendText(owner, alert.getUrl(), key, text, "답장할 수 없습니다.");
        notificationService.updateRead(alert);
    }

    private void sendText(Member owner, String roomId, String key, String text, String failureMessage) {
        ChatMessageRequestDto message = ChatMessageRequestDto.builder().id(key).roomId(roomId).email(owner.getEmail())
                .type(MessageType.TALK).message(text).build();
        ResponseEntity<?> result = messageSend(message);
        if (!result.getStatusCode().is2xxSuccessful()) {
            throw new ResponseStatusException(result.getStatusCode(), failureMessage);
        }
    }

    public ResponseEntity<?> messageSend(ChatMessageRequestDto dto) {
        if (dto.getRoomId() == null || dto.getType() == null) {
            return failure(HttpStatus.BAD_REQUEST, "채팅 메시지의 형식이 올바르지 않습니다");
        }
        if (dto.getSharedBoardId() != null && (dto.getType() != MessageType.TALK || dto.getSharedBoardId() < 1)) {
            return failure(HttpStatus.BAD_REQUEST, "공유할 게시글을 확인해 주세요.");
        }
        Member member = memberService.findMember(dto.getEmail());
        if (member.isAccessBlocked()) return failure(HttpStatus.FORBIDDEN, "채팅을 전송할 수 없습니다");

        return transactions.write(() -> sendInRoom(dto, member));
    }

    private ResponseEntity<?> sendInRoom(ChatMessageRequestDto dto, Member member) {
        ChatRoom room = roomService.findForUpdate(dto.getRoomId());
        if (room == null) {
            return dto.getType() == MessageType.QUIT ? ApiResponses.ok(Map.of("result", 1L))
                    : failure(HttpStatus.NOT_FOUND, "채팅방이 존재하지 않습니다");
        }
        boolean participant = roomMemberService.exist(member, room);
        if (dto.getType() == MessageType.QUIT && !participant) return ApiResponses.ok(Map.of("result", 1L));
        if (dto.getType() != MessageType.ENTER && !participant) {
            return failure(HttpStatus.FORBIDDEN, "채팅방 참여자만 메시지를 전송할 수 있습니다");
        }

        return switch (dto.getType()) {
            case ENTER -> join(dto, member, room, participant);
            case QUIT -> leave(dto, member, room);
            case TALK, IMAGE -> persistMessage(dto, member, room);
            case CALL -> failure(HttpStatus.BAD_REQUEST, "통화 기록은 직접 전송할 수 없습니다.");
        };
    }

    private ResponseEntity<?> join(ChatMessageRequestDto dto, Member member, ChatRoom room, boolean participant) {
        if (participant) return ApiResponses.ok(Map.of("result", 1L));
        if (!room.allowsJoin(member)) return failure(HttpStatus.FORBIDDEN, "참여할 수 없는 채팅방입니다");

        roomMemberService.save(member, room);
        room.addCount();
        if (changes != null) changes.room(room, member, "ROOM", null);
        sendMembershipEvent(dto, member.getName() + "님이 입장했습니다");
        return ApiResponses.ok(Map.of("result", 1L));
    }

    private ResponseEntity<?> leave(ChatMessageRequestDto dto, Member member, ChatRoom room) {
        if (changes != null) {
            changes.room(room, member, "ROOM", null);
            changes.personal(member,room.getRoomId(),"LEFT",null);
        }
        roomMemberService.delete(member, room);
        room.subCount();
        if (room.getCount() > 0) {
            sendMembershipEvent(dto, member.getName() + "님이 퇴장했습니다");
        } else {
            for (ChatMessage message : messageService.find(room)) {
                imageS3Service.deleteImg(chatMessageImgService.findMessage(message.getId()));
                chatMessageImgService.deleteMessage(message.getId());
            }
            messageService.deleteByRoom(room);
            roomService.delete(room.getRoomId());
        }
        return ApiResponses.ok(Map.of("result", 1L));
    }

    private void sendMembershipEvent(ChatMessageRequestDto dto, String text) {
        dto.setId(UUID.randomUUID().toString());
        dto.setMessage(text);
        dto.setReplyToId(null);
        dto.setRegisterTime(LocalDateTime.now());
        dto.setList(null);
        dto.setRoom(null);
        dto.setMember(null);
        producer.sendMessage(dto);
    }

    private ResponseEntity<?> persistMessage(ChatMessageRequestDto dto, Member member, ChatRoom room) {
        boolean textMessage = dto.getType() == MessageType.TALK;
        String text = dto.getMessage();
        if (textMessage && dto.getSharedBoardId() == null && (text == null || text.isBlank() || text.length() > 255)) {
            return failure(HttpStatus.BAD_REQUEST, "메시지를 1~255자로 입력해주세요");
        }
        String messageId = dto.getId();
        if (textMessage && messageId == null) {
            messageId = UUID.randomUUID().toString();
        } else if (messageId == null || !isUuid(messageId)) {
            return failure(HttpStatus.BAD_REQUEST, "메시지 ID가 올바르지 않습니다");
        }

        ChatMessage existing = messageService.findExisting(messageId).orElse(null);
        if (existing != null) {
            boolean sameMessage = existing.getRoom().getId().equals(room.getId())
                    && existing.getMember().getId().equals(member.getId())
                    && existing.getType() == dto.getType()
                    && Objects.equals(existing.getSharedBoardId(), dto.getSharedBoardId());
            if (!sameMessage) {
                return failure(HttpStatus.CONFLICT, "메시지를 전송할 수 없습니다");
            }
            return messageReceipt(messageId);
        }

        if (dto.getSharedBoardId() != null) {
            if (!boards.isVisible(dto.getSharedBoardId(), member)) {
                return failure(HttpStatus.NOT_FOUND, "삭제되었거나 공유할 수 없는 게시글입니다.");
            }
            dto.setMessage("게시글을 공유했습니다.");
            dto.setList(null);
            dto.setReplyToId(null);
            return saveAndPublish(dto, messageId, member, room);
        }
        return textMessage ? persistTextMessage(dto, messageId, member, room)
                : persistImageMessage(dto, messageId, member, room);
    }

    private ResponseEntity<?> persistTextMessage(ChatMessageRequestDto dto, String messageId, Member member, ChatRoom room) {
        String text = dto.getMessage();
        int risk = ChatMessage.CENSORED_MESSAGE.equals(text) ? 0 : moderation.validate(text, member);
        if (risk == 3) return failure(HttpStatus.FORBIDDEN, "채팅을 전송할 수 없습니다");
        if (risk > 0) dto.setMessage(ChatMessage.CENSORED_MESSAGE);
        dto.setList(null);
        if (dto.getReplyToId() != null) {
            String reference = messageService.findReference(room, member, dto.getReplyToId())
                    .map(ChatMessage::getId)
                    .orElse(null);
            dto.setReplyToId(reference);
        }
        return saveAndPublish(dto, messageId, member, room);
    }

    private ResponseEntity<?> persistImageMessage(ChatMessageRequestDto dto, String messageId, Member member, ChatRoom room) {
        ChatImageUpload upload = uploads.lock(messageId);
        if (upload == null || !upload.canAttach(member.getId(), room.getId(), LocalDateTime.now())) {
            return failure(HttpStatus.NOT_FOUND, PHOTO_UNAVAILABLE);
        }
        List<String> urls = chatMessageImgService.findMessage(messageId).stream()
                .map(ChatMessageImg::getImgSrc)
                .toList();
        if (urls.isEmpty()) return failure(HttpStatus.NOT_FOUND, PHOTO_UNAVAILABLE);

        dto.setList(urls);
        dto.setMessage("사진을 보냈습니다");
        dto.setReplyToId(null);
        uploads.delete(upload);
        return saveAndPublish(dto, messageId, member, room);
    }

    private ResponseEntity<?> saveAndPublish(ChatMessageRequestDto dto, String messageId, Member member, ChatRoom room) {
        dto.setId(messageId);
        dto.setRoom(room);
        dto.setMember(member);
        ChatMessage saved = messageService.save(dto.toEntity());
        dto.setRegisterTime(saved.getRegisterTime());
        room.setLastMessage(saved.displayMessage());
        room.setLastChatTime(saved.getRegisterTime());
        dto.setRoom(null);
        dto.setMember(null);
        producer.sendMessage(dto);
        notifyParticipants(room, member, messageId);
        producer.activity(Activity.of(dto.getType() == MessageType.IMAGE ? Activity.Kind.IMAGE : Activity.Kind.TALK,
                member.getId(), room.getRoomId(), null));
        if (dto.getSharedBoardId() != null)
            producer.activity(Activity.of(Activity.Kind.SHARE, member.getId(), dto.getSharedBoardId(), null));
        if (changes != null) changes.room(room, member, "POSTED", messageId);
        return messageReceipt(messageId);
    }

    private ResponseEntity<?> messageReceipt(String messageId) {
        return ApiResponses.ok(Map.of("result", 1L, "id", messageId));
    }

    private boolean isUuid(String id) {
        try {
            return id.equals(UUID.fromString(id).toString());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private void notifyParticipants(ChatRoom room, Member member, String messageId) {
        List<ChatRoomMember> targets = roomMemberService.findMember(room, member).stream()
                .filter(roomMember -> !chatPresenceService.watching(room.getRoomId(), roomMember.getMember()))
                .toList();
        notificationService.notifyChat(targets, member, messageId);
    }

    private ResponseEntity<?> failure(HttpStatus status, String message) {
        return ApiResponses.status(status, Map.of("result", -1L, "message", message));
    }
}

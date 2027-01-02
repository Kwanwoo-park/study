package spring.study.chat.service;

import org.springframework.data.domain.Slice;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import spring.study.admin.dto.ActiveRoom;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatSearchResult;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.repository.ChatMessageRepository;
import spring.study.common.search.KeyboardSearch;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatMessageService {
    private final ChatMessageRepository chatMessageRepository;

    @Transactional(readOnly = true)
    public Set<Long> hiddenPreviews(Member me) { return chatMessageRepository.hiddenPreviews(me); }

    @Transactional(readOnly = true)
    public Slice<ChatSearchResult> search(ChatRoom room, Member member, String query, LocalDateTime start, LocalDateTime end, int page) {
        return chatMessageRepository.searchVisible(room, member, KeyboardSearch.containsPatterns(query),
                ChatMessage.CENSORED_MESSAGE, start, end, PageRequest.of(page, 50));
    }

    @Transactional
    public ChatMessage save(ChatMessage message) {
        return chatMessageRepository.save(message);
    }

    public List<ChatMessageRequestDto> checkMessage(List<ChatMessageRequestDto> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        for (ChatMessageRequestDto message : messages) {
            if (message == null || message.getId() == null || message.getId().isBlank() || message.getRoomId() == null || message.getEmail() == null || message.getType() == null)
                throw new IllegalArgumentException("Invalid chat event");
        }

        return messages;
    }

    @Transactional
    public List<ChatMessageRequestDto> saveBatch(Map<String, ChatRoom> rooms, Map<String, Member> members, Map<String, ChatMessage> existing, List<ChatMessageRequestDto> messages) {
        List<ChatMessageRequestDto> validMessages = new ArrayList<>();
        List<ChatMessage> newMessages = new ArrayList<>();
        Set<String> deliveredIds = new HashSet<>();

        for (ChatMessageRequestDto message : messages) {
            if (!deliveredIds.add(message.getId()))
                continue;

            ChatMessage saved = existing.get(message.getId());
            // A call event only delivers a record already written at call completion.
            if (message.getType() == MessageType.CALL && saved == null) continue;
            if (saved != null && !restoreStoredMessage(message, saved)) continue;

            ChatRoom room = rooms.get(message.getRoomId());
            Member member = members.get(message.getEmail());

            if (room == null || member == null) {
                log.warn("Skipping chat event because its room or member no longer exists. messageId={}, roomId={}",
                        message.getId(), message.getRoomId());
                continue;
            }

            message.setRoom(room);
            message.setMember(member);
            validMessages.add(message);

            if (!existing.containsKey(message.getId())) {
                newMessages.add(message.toEntity());
            }
        }

        Map<String, LocalDateTime> savedTimes = new HashMap<>();
        chatMessageRepository.saveAll(newMessages).forEach(message -> savedTimes.put(message.getId(), message.getRegisterTime()));
        for (ChatMessageRequestDto message : validMessages) {
            if (savedTimes.containsKey(message.getId())) message.setRegisterTime(savedTimes.get(message.getId()));
        }
        updateRoomSummaries(validMessages, rooms);

        return validMessages;
    }

    private boolean restoreStoredMessage(ChatMessageRequestDto event, ChatMessage stored) {
        // A replay of the creation event must not reveal deleted or edited text.
        if (stored.isEdited() || stored.getStatus() == ChatMessageStatus.DELETED_FOR_ALL) return false;
        if (stored.getType() != event.getType()) return false;
        if (!stored.getRoom().getRoomId().equals(event.getRoomId())) return false;
        if (!stored.getMember().getEmail().equals(event.getEmail())) return false;

        event.setMessage(stored.getMessage());
        event.setRegisterTime(stored.getRegisterTime());
        event.setReplyToId(stored.getReplyToId());
        event.setSharedBoardId(stored.getSharedBoardId());
        return true;
    }

    @Transactional(readOnly = true)
    public ChatMessage findById(String id) {
        return chatMessageRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "메시지를 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public Optional<ChatMessage> findExisting(String id) {
        return chatMessageRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public Optional<ChatMessage> findReference(ChatRoom room, Member member, String id) {
        if (id == null || id.isBlank() || id.length() > 255) return Optional.empty();
        return chatMessageRepository.findVisibleReference(room, member, id);
    }

    @Transactional(readOnly = true)
    public List<ChatSearchResult> linkSources(ChatRoom room, Member member, List<String> ids) {
        return chatMessageRepository.findLinkSources(room, member, ids, ChatMessage.CENSORED_MESSAGE);
    }

    @Transactional(readOnly = true)
    public Set<String> visibleReferenceIds(ChatRoom room, Member member, List<String> ids) {
        return ids.isEmpty() ? Set.of() : chatMessageRepository.visibleReferenceIds(room, member, ids);
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> find(ChatRoom room) {
        return chatMessageRepository.findByRoom(room);
    }

    @Transactional(readOnly = true)
    public Page<ActiveRoom> findActiveChatting(LocalDateTime start, LocalDateTime end, Pageable pageable) {
        return chatMessageRepository.activeRooms(start, end, pageable);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> loadChatting(int cursor, int limit, ChatRoom room, Member member) {
        return chatMessageRepository.findVisibleByRoom(room, member, PageRequest.of(cursor, limit));
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> loadBefore(ChatRoom room, Member member, String cursor, int limit) {
        int split = cursor.indexOf('|');
        if (split < 1 || cursor.length() > 300 || split == cursor.length() - 1)
            throw new IllegalArgumentException("채팅 조회 기준을 확인해 주세요");
        try {
            LocalDateTime time = LocalDateTime.parse(cursor.substring(0, split));
            return chatMessageRepository.findVisibleBefore(room, member, time, cursor.substring(split + 1), PageRequest.of(0, limit));
        } catch (java.time.format.DateTimeParseException invalid) {
            throw new IllegalArgumentException("채팅 조회 기준을 확인해 주세요");
        }
    }

    @Transactional(readOnly = true)
    public boolean hasNewer(ChatRoom room, Member member, ChatMessage cursor) {
        return chatMessageRepository.existsVisibleAfter(room, member, cursor.getRegisterTime(), cursor.getId());
    }

    @Transactional(readOnly = true)
    public Slice<ChatMessageResponseDto> loadAfter(ChatRoom room, Member member, ChatMessage cursor, int limit) {
        return chatMessageRepository.findVisibleAfter(room, member, cursor.getRegisterTime(), cursor.getId(), PageRequest.of(0, limit));
    }

    @Transactional
    public void edit(ChatMessage message, String content, Member member) {
        validateOwner(message, member);
        validateEditable(message);
        message.edit(content, member.getRole() == Role.ADMIN);
    }

    private void validateEditable(ChatMessage message) {
        if (message.getType() != MessageType.TALK || message.getSharedBoardId() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "텍스트 메시지만 수정할 수 있습니다.");
        }
        if (message.getStatus() == ChatMessageStatus.DELETED_FOR_ALL) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "삭제된 메시지는 수정할 수 없습니다.");
        }
        if (message.isCensored()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "금칙어 사용으로 검열된 메시지는 수정할 수 없습니다.");
        }
        if (message.getRegisterTime() == null
                || !message.getRegisterTime().plusDays(1L).isAfter(LocalDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "전송 후 1일이 지난 메시지는 수정할 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ChatMessage> findAllById(List<String> idList) {
        Map<String, ChatMessage> existing = new HashMap<>();

        chatMessageRepository.findAllById(idList).forEach(message -> existing.put(message.getId(), message));

        return existing;
    }

    @Transactional
    public void deleteForAll(ChatMessage message, Member member) {
        boolean admin = member.getRole() == Role.ADMIN;
        if (!admin && !message.getMember().getId().equals(member.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "본인이 작성한 메시지만 모두에게 삭제할 수 있습니다.");
        }
        if (message.getType() != MessageType.TALK && message.getType() != MessageType.IMAGE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "입장·퇴장 및 통화 기록은 삭제할 수 없습니다.");
        }
        LocalDateTime sentAt = message.getRegisterTime();
        if (!admin && (sentAt == null || !sentAt.isAfter(LocalDateTime.now().minusMinutes(30)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "전송 후 30분이 지난 메시지는 모두에게 삭제할 수 없습니다.");
        }
        message.deleteForAll(admin);
    }

    @Transactional(readOnly = true)
    public Optional<ChatMessage> findLatestVisible(ChatRoom room) {
        return chatMessageRepository.findFirstByRoomAndStatusOrderByRegisterTimeDesc(room, ChatMessageStatus.ACTIVE);
    }

    private void updateRoomSummaries(List<ChatMessageRequestDto> messages, Map<String, ChatRoom> rooms) {
        Map<String, ChatMessageRequestDto> latestByRoom = new HashMap<>();

        for (ChatMessageRequestDto message : messages) {
            if (message.getRegisterTime() == null) {
                continue;
            }

            ChatMessageRequestDto current = latestByRoom.get(message.getRoomId());

            if (current == null || message.getRegisterTime().isAfter(current.getRegisterTime())) {
                latestByRoom.put(message.getRoomId(), message);
            }
        }

        latestByRoom.forEach((roomId, latestMessage) -> {
            ChatRoom room = rooms.get(roomId);
            LocalDateTime currentLastChatTime = room.getLastChatTime();

            if (currentLastChatTime == null || latestMessage.getRegisterTime().isAfter(currentLastChatTime)) {
                room.setLastChatTime(latestMessage.getRegisterTime());
                room.setLastMessage(latestMessage.getMessage());
            }
        });
    }

    public void validateOwner(ChatMessage message, Member member) {
        if (member.getRole() != Role.ADMIN && !message.getMember().getId().equals(member.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "본인 또는 관리자만 메시지를 수정할 수 있습니다.");
        }
    }

    public void deleteByRoom(ChatRoom room) {
        chatMessageRepository.deleteByRoom(room);
    }

    public void deleteByMember(Member member) {
        chatMessageRepository.deleteByMember(member);
    }

    public void deleteById(String id) {
        chatMessageRepository.deleteById(id);
    }
}

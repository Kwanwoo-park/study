package spring.study.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.repository.ChatMessageRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ChatMessageServiceTest {
    private final ChatMessageService service = new ChatMessageService(mock(ChatMessageRepository.class));
    private final Member owner = Member.builder().id(1L).email("owner@example.test").role(Role.USER).build();
    private final ChatMessage message = ChatMessage.builder()
            .id("message-1").message("원본 메시지").type(MessageType.TALK).member(owner)
            .room(ChatRoom.builder().id(1L).roomId("room-1").build()).build();

    @BeforeEach
    void timestampMessage() {
        message.changeRegisterTime(LocalDateTime.now());
    }

    @Test
    void historyAndLiveMessagesExposeOnlyTheSameSenderSummary() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        owner.setName("sender");
        owner.setPhone("private-phone");
        message.getRoom().setLastMessage("hidden-preview");
        ChatMessageRequestDto live = ChatMessageRequestDto.builder().room(message.getRoom())
                .roomId("room-1").member(owner).email(owner.getEmail()).build();
        JsonNode history = mapper.valueToTree(new ChatMessageResponseDto(message));
        JsonNode event = mapper.valueToTree(live);

        assertEquals(owner.getEmail(), history.path("member").path("email").asText());
        assertEquals("sender", history.path("member").path("name").asText());
        assertEquals(history.path("member"), event.path("member"));
        assertEquals("room-1", event.path("roomId").asText());
        assertFalse(history.path("member").has("phone"));
        assertFalse(history.path("member").has("birth"));
        assertFalse(history.path("member").has("warningCount"));
        assertFalse(history.has("room"));
        assertFalse(event.has("room"));
    }

    @Test
    void editedTextIsVisibleToOtherParticipants() {
        service.edit(message, "수정", owner);
        assertEquals("수정", ChatMessageEventDto.updated(message).message());
        assertTrue(message.isEdited());
    }

    @ParameterizedTest
    @CsvSource({"1440, false", "0, true"})
    void expiredOrCensoredTextCannotBeEdited(int ageMinutes, boolean censored) {
        message.changeRegisterTime(LocalDateTime.now().minusMinutes(ageMinutes));
        if (censored) message.setMessage(ChatMessage.CENSORED_MESSAGE);
        String original = message.getMessage();

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.edit(message, "수정", owner));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(original, message.getMessage());
        assertFalse(message.isEdited());
    }

    @Test
    void callRecordsCanOnlyBeDeliveredFromTheStoredOriginal() {
        message.setType(MessageType.CALL);
        message.setMessage("음성 통화 · 03:12");
        assertThrows(ResponseStatusException.class, () -> service.edit(message, "수정", owner));
        assertThrows(ResponseStatusException.class, () -> service.deleteForAll(message, owner));
        var rooms = Map.of("room-1", message.getRoom());
        var members = Map.of(owner.getEmail(), owner);
        var event = ChatMessageRequestDto.builder().id(message.getId()).type(MessageType.CALL)
                .email(owner.getEmail()).roomId("room-1").message("잘못된 내용").build();
        assertTrue(service.saveBatch(rooms, members, Map.of(), List.of(event)).isEmpty());
        var delivered = service.saveBatch(rooms, members, Map.of(message.getId(), message), List.of(event));
        assertEquals(message.getMessage(), delivered.get(0).getMessage());
        event.setType(MessageType.TALK);
        assertTrue(service.saveBatch(rooms, members, Map.of(message.getId(), message), List.of(event)).isEmpty());
    }

    @Test
    void sharedPostLinkLastsUntilDeleteForAll() {
        message.setSharedBoardId(42L);
        assertEquals(42L, new ChatMessageResponseDto(message).getSharedBoardId());
        assertThrows(ResponseStatusException.class, () -> service.edit(message, "다른 글", owner));
        service.deleteForAll(message, owner);
        assertNull(new ChatMessageResponseDto(message).getSharedBoardId());
    }

    @Test
    void onlyAdminCanDeleteExpiredMessagesForAll() {
        message.changeRegisterTime(LocalDateTime.now().minusMinutes(30));
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.deleteForAll(message, owner));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(ChatMessageStatus.ACTIVE, message.getStatus());

        Member admin = Member.builder().id(2L).role(Role.ADMIN).build();
        service.deleteForAll(message, admin);
        assertEquals(ChatMessageStatus.DELETED_FOR_ALL, message.getStatus());
        assertTrue(message.isDeletedByAdmin());
        assertEquals("관리자에 의해 삭제된 메시지입니다", new ChatMessageResponseDto(message).getMessage());
        assertEquals("관리자에 의해 삭제된 메시지입니다", ChatMessageEventDto.deletedForAll(message).message());
    }
}

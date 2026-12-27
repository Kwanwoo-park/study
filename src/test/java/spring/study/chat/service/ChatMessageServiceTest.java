package spring.study.chat.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.repository.ChatMessageRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;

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

        var error = assertThrows(ResponseStatusException.class, () -> service.edit(message, "수정", owner));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(original, message.getMessage());
        assertFalse(message.isEdited());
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
        var error = assertThrows(ResponseStatusException.class, () -> service.deleteForAll(message, owner));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(ChatMessageStatus.ACTIVE, message.getStatus());

        var admin = Member.builder().id(2L).role(Role.ADMIN).build();
        service.deleteForAll(message, admin);
        assertEquals(ChatMessageStatus.DELETED_FOR_ALL, message.getStatus());
        assertTrue(message.isDeletedByAdmin());
        assertEquals("관리자에 의해 삭제된 메시지입니다", new ChatMessageResponseDto(message).getMessage());
        assertEquals("관리자에 의해 삭제된 메시지입니다", ChatMessageEventDto.deletedForAll(message).message());
    }
}

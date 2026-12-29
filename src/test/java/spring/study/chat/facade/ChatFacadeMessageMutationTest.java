package spring.study.chat.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import spring.study.chat.component.ChatMessageUpdates;
import spring.study.chat.client.ChatChanges;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;
import spring.study.aws.service.ImageS3Service;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.repository.ChatMessageRepository;
import spring.study.chat.entity.*;
import spring.study.chat.service.*;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatFacadeMessageMutationTest {
    @Mock private ChatRoomService roomService;
    @Mock private ChatRoomMemberService roomMemberService;
    private final ChatMessageRepository messages = mock();
    @Spy private ChatMessageService messageService = new ChatMessageService(messages);
    @Mock private ChatMessageHiddenService messageHiddenService;
    @Mock private ChatMessageImgService messageImgService;
    @Mock private MemberService memberService;
    @Mock private ImageS3Service imageS3Service;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private ChatChanges changes;
    private ChatApiFacade chatApiFacade;
    private final Member member = Member.builder().id(1L).email("member@example.test").role(Role.USER).build();
    private final ChatRoom room = ChatRoom.builder().id(1L).roomId("room-1").name("room").count(2L).build();
    private final ChatMessage message = ChatMessage.builder().id("message-1").message("원본")
            .type(MessageType.TALK).member(member).room(room).build();

    @BeforeEach
    void joinRoom() {
        var updates = new ChatMessageUpdates(messageService, roomService, changes, messagingTemplate);
        chatApiFacade = new ChatApiFacade(roomService, roomMemberService, messageService, messageHiddenService,
                messageImgService, memberService, imageS3Service, updates, null, null);
        when(roomMemberService.exist(member, room)).thenReturn(true);
        message.changeRegisterTime(LocalDateTime.now());
    }

    @Test
    void loadingHistoryOnlyReportsThePreviousBoundary() {
        LocalDateTime boundary = LocalDateTime.of(2026, 12, 1, 9, 30);
        when(roomService.find(room.getRoomId())).thenReturn(room);
        ChatRoomMember membership = new ChatRoomMember(member, room);
        membership.markRead(boundary);
        when(roomMemberService.find(member, room)).thenReturn(membership);
        doReturn(List.of(new ChatMessageResponseDto(message))).when(messageService).loadChatting(0, 10, room, member);

        Map<?, ?> first = (Map<?, ?>) chatApiFacade.loadChatting(room.getRoomId(), member, 0, 10).getBody();
        Map<?, ?> previous = (Map<?, ?>) chatApiFacade.loadPreviousChatting(room.getRoomId(), member, 1, 10).getBody();

        assertThat(first.get("lastReadAt")).isEqualTo(boundary.toString());
        assertThat(first.get("nextCursor")).isEqualTo(2);
        assertThat(previous.containsKey("lastReadAt")).isFalse();
        assertThat(previous.get("nextCursor")).isEqualTo(0);
        verify(roomMemberService, never()).advance(any(), any(), any(), any());
    }

    @Test
    void roomMemberCannotEditOrBroadcastAnotherAuthorsMessage() {
        Member author = Member.builder().id(2L).role(Role.USER).build();
        ChatMessage other = ChatMessage.builder().id("other").member(author).room(room)
                .message("원본").type(MessageType.TALK).build();
        other.changeRegisterTime(LocalDateTime.now());
        when(messages.findById(other.getId())).thenReturn(Optional.of(other));
        ChatMessageRequestDto edit = ChatMessageRequestDto.builder().message("변경").build();

        assertThatThrownBy(() -> chatApiFacade.updateMessage(other.getId(), edit, member))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(other.getMessage()).isEqualTo("원본");
        verifyNoInteractions(roomService, messagingTemplate);
    }

    @Test
    void deleteForMeShouldOnlyCreatePersonalHiddenState() {
        when(messages.findById(message.getId())).thenReturn(Optional.of(message));

        chatApiFacade.deleteMessage(message.getId(), ChatMessageDeleteScope.ME, member);

        verify(messageHiddenService).hideForMember(message, member);
        assertThat(message.getStatus()).isEqualTo(ChatMessageStatus.ACTIVE);
        verifyNoInteractions(messagingTemplate);
        verify(messageImgService, never()).deleteMessage(any());
        verify(imageS3Service, never()).deleteImg(any());
        assertThat(new ChatMessageResponseDto(message).getMessage()).isEqualTo("원본");
    }

    @Test
    void deletingForAllBroadcastsAndKeepsImage() {
        when(messages.findById(message.getId())).thenReturn(Optional.of(message));

        chatApiFacade.deleteMessage(message.getId(), ChatMessageDeleteScope.ALL, member);

        verify(changes).room(room, member, "DELETED_FOR_ALL", message.getId());
        verify(messagingTemplate).convertAndSend(
                eq("/sub/chat/room/room-1"),
                argThat((ChatMessageEventDto event) -> event.action().equals("DELETED_FOR_ALL")
                        && event.id().equals(message.getId())
                        && event.message().equals("삭제된 메시지입니다"))
        );
        verify(messageImgService, never()).deleteMessage(any());
        verify(imageS3Service, never()).deleteImg(any());
        assertThat(new ChatMessageResponseDto(message).getMessage()).isEqualTo("삭제된 메시지입니다");
    }
}

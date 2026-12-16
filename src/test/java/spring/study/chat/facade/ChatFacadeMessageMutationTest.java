package spring.study.chat.facade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import spring.study.aws.service.ImageS3Service;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.dto.ChatMessageResponseDto;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatFacadeMessageMutationTest {
    @Mock private ChatRoomService roomService;
    @Mock private ChatRoomMemberService roomMemberService;
    @Mock private ChatMessageService messageService;
    @Mock private ChatMessageHiddenService messageHiddenService;
    @Mock private ChatMessageImgService messageImgService;
    @Mock private MemberService memberService;
    @Mock private ImageS3Service imageS3Service;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @InjectMocks private ChatFacade chatFacade;

    @Test
    void loadingHistoryOnlyReportsThePreviousBoundary() {
        Member member = member(1L);
        ChatMessage original = message(member);
        ChatRoom room = original.getRoom();
        var boundary = LocalDateTime.of(2026, 12, 1, 9, 30);
        when(roomService.find(room.getRoomId())).thenReturn(room);
        when(roomMemberService.exist(member, room)).thenReturn(true);
        var membership = ChatRoomMember.builder().member(member).room(room).build();
        membership.markRead(boundary);
        when(roomMemberService.find(member, room)).thenReturn(membership);
        when(messageService.loadChatting(0, 10, room, member)).thenReturn(List.of(new ChatMessageResponseDto(original)));
        when(messageService.loadChatting(1, 10, room, member)).thenReturn(List.of());

        var first = (Map<?, ?>) chatFacade.loadChatting(room.getRoomId(), member, 0, 10).getBody();
        var previous = (Map<?, ?>) chatFacade.loadPreviousChatting(room.getRoomId(), member, 1, 10).getBody();

        assertThat(first.get("lastReadAt")).isEqualTo(boundary.toString());
        assertThat(first.get("nextCursor")).isEqualTo(2);
        assertThat(previous.containsKey("lastReadAt")).isFalse();
        assertThat(previous.get("nextCursor")).isEqualTo(0);
        verify(roomMemberService).find(member, room);
        verify(roomMemberService, never()).advance(any(), any(), any(), any());
    }

    @Test
    void deleteForMeShouldOnlyCreatePersonalHiddenState() {
        Member member = member(1L);
        ChatMessage message = message(member);
        when(messageService.findById(message.getId())).thenReturn(message);
        when(roomMemberService.exist(member, message.getRoom())).thenReturn(true);

        chatFacade.deleteMessage(message.getId(), ChatMessageDeleteScope.ME, member);

        verify(messageHiddenService).hideForMember(message, member);
        verify(messageService, never()).deleteForAll(any(), any());
        verifyNoInteractions(messagingTemplate);
        verify(messageImgService, never()).deleteMessage(any());
        verify(imageS3Service, never()).deleteImg(any());
        assertThat(new ChatMessageResponseDto(message).getMessage()).isEqualTo("원본");
    }

    @Test
    void deletingForAllBroadcastsAndKeepsImage() {
        Member owner = member(1L);
        ChatMessage message = message(owner);
        when(messageService.findById(message.getId())).thenReturn(message);
        when(roomMemberService.exist(owner, message.getRoom())).thenReturn(true);
        message.deleteForAll();
        when(messageService.deleteForAll(message.getId(), owner)).thenReturn(message);
        when(messageService.findLatestVisible(message.getRoom())).thenReturn(Optional.empty());

        chatFacade.deleteMessage(message.getId(), ChatMessageDeleteScope.ALL, owner);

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

    private ChatMessage message(Member owner) {
        return ChatMessage.builder()
                .id("message-1")
                .message("원본")
                .type(MessageType.TALK)
                .member(owner)
                .room(ChatRoom.builder()
                        .id(1L)
                        .roomId("room-1")
                        .name("room")
                        .count(2L)
                        .build())
                .build();
    }

    private Member member(Long id) {
        return Member.builder()
                .id(id)
                .email("member" + id + "@test.com")
                .role(Role.USER)
                .build();
    }
}

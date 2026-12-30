package spring.study.chat.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.service.BoardService;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.ChatImageUpload;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.controller.ChatWebSocketApiController;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.service.ChatMessageImgService;
import spring.study.chat.service.ChatImageUploadService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatPresenceService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.component.ModerationPolicy;
import spring.study.kafka.component.MessageProducer;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.notification.service.NotificationService;

import java.util.List;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class ChatSendFacadeTest {

    private final ChatRoomService roomService = mock(ChatRoomService.class);
    private final ChatRoomMemberService roomMemberService = mock(ChatRoomMemberService.class);
    private final ChatMessageService messageService = mock(ChatMessageService.class);
    private final ChatMessageImgService chatMessageImgService = mock(ChatMessageImgService.class);
    private final MemberService memberService = mock(MemberService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final MessageProducer producer = mock(MessageProducer.class);
    private final TransactionRunner transactions = mock(TransactionRunner.class);
    private final ModerationPolicy moderation = mock(ModerationPolicy.class);
    private final ChatImageUploadService uploads = mock(ChatImageUploadService.class);
    private final BoardService boards = mock(BoardService.class);
    private final ChatSendApiFacade chatSendApiFacade = new ChatSendApiFacade(
            roomService, roomMemberService, messageService, chatMessageImgService, mock(ImageS3Service.class),
            memberService, mock(ChatPresenceService.class), notificationService, producer, transactions,
            moderation, uploads, boards);

    private final Member sender = createMember(1L, "sender@example.test");
    private final ChatRoom room = ChatRoom.builder().id(1L).roomId("room").build();

    @BeforeEach
    void prepareRoom() {
        when(roomService.findForUpdate("room")).thenReturn(room);
        when(memberService.findMember(sender.getEmail())).thenReturn(sender);
        when(roomMemberService.exist(sender, room)).thenReturn(true);
        when(messageService.save(any())).thenAnswer(call -> call.getArgument(0));
        doAnswer(invocation -> invocation.<Supplier<?>>getArgument(0).get()).when(transactions).write(any());
    }

    @Test
    void membersCannotSendCallRecords() {
        ChatMessageRequestDto dto = ChatMessageRequestDto.builder().roomId("room").message("음성 통화 · 01:23")
                .type(MessageType.CALL).email(sender.getEmail()).build();
        assertThat(chatSendApiFacade.messageSend(dto).getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(messageService, producer, notificationService);
    }

    @Test
    void socketUsesAuthenticatedSender() {
        ChatMessageRequestDto dto = ChatMessageRequestDto.builder().roomId("room").message("hello")
                .type(MessageType.TALK).email("forged@test.com").build();
        ChatWebSocketApiController controller = new ChatWebSocketApiController(chatSendApiFacade, mock(AudioCallApiFacade.class));
        assertThat(controller.sendMessage(dto, sender::getEmail).getStatusCode().value()).isEqualTo(200);

        assertThat(dto.getEmail()).isEqualTo(sender.getEmail());
        verify(producer).sendMessage(dto);
    }

    @Test
    void retriesOfTheSameTextDoNotSaveOrNotifyAgain() {
        String id = UUID.randomUUID().toString();
        ChatMessage saved = ChatMessage.builder().id(id).room(room).member(sender).type(MessageType.TALK).message("hello").build();
        when(messageService.findExisting(id)).thenReturn(Optional.empty()).thenReturn(Optional.of(saved));

        for (int attempt = 0; attempt < 2; attempt++) {
            ChatMessageRequestDto message = ChatMessageRequestDto.builder().id(id).roomId("room")
                    .type(MessageType.TALK).email(sender.getEmail()).message("hello").build();
            assertThat(chatSendApiFacade.messageSend(message).getStatusCode().is2xxSuccessful()).isTrue();
        }
        verify(messageService).save(any());
        verify(producer).sendMessage(any());
        verify(notificationService).notifyChat(List.of(), sender, id);
    }

    @ParameterizedTest
    @EnumSource(value = MessageType.class, names = {"TALK", "IMAGE"})
    void rejectsNonMembersBeforeSavingOrQueuing(MessageType type) {
        when(roomMemberService.exist(sender, room)).thenReturn(false);
        ChatMessageRequestDto request = ChatMessageRequestDto.builder().id(UUID.randomUUID().toString()).roomId("room")
                .type(type).email(sender.getEmail()).message("hello").build();
        assertThat(chatSendApiFacade.messageSend(request).getStatusCode().value()).isEqualTo(403);
        verifyNoInteractions(messageService, uploads, producer, notificationService);
    }

    @Test
    void sharingChecksRoomAndPostAccessAndSendsOnce() {
        String id = UUID.randomUUID().toString();
        ChatMessageRequestDto share = ChatMessageRequestDto.builder().id(id).type(MessageType.TALK).roomId("room")
                .email(sender.getEmail()).sharedBoardId(42L).message("client text").list(List.of("client image")).build();
        when(roomMemberService.exist(sender, room)).thenReturn(false, true);
        assertThat(chatSendApiFacade.messageSend(share).getStatusCode().value()).isEqualTo(403);
        verifyNoInteractions(boards, messageService, producer, notificationService);

        assertThat(chatSendApiFacade.messageSend(share).getStatusCode().value()).isEqualTo(404);
        verify(messageService, never()).save(any());
        when(boards.isVisible(42L, sender)).thenReturn(true);
        assertThat(chatSendApiFacade.messageSend(share).getStatusCode().value()).isEqualTo(200);
        assertThat(share.getMessage()).isEqualTo("게시글을 공유했습니다.");
        assertThat(share.getList()).isNull();
        assertThat(share.toEntity().getSharedBoardId()).isEqualTo(42L);

        ChatMessage saved = ChatMessage.builder().id(id).room(room).member(sender)
                .type(MessageType.TALK).sharedBoardId(42L).build();
        when(messageService.findExisting(id)).thenReturn(Optional.of(saved));
        assertThat(chatSendApiFacade.messageSend(share).getStatusCode().value()).isEqualTo(200);
        share.setSharedBoardId(43L);
        assertThat(chatSendApiFacade.messageSend(share).getStatusCode().value()).isEqualTo(409);
        verify(messageService).save(any());
        verify(producer).sendMessage(share);
    }

    @Test
    void moderatesTextBeforeSavingOrQueuing() {
        when(moderation.validate("reviewed message", sender)).thenReturn(3);

        ChatMessageRequestDto request = ChatMessageRequestDto.builder().type(MessageType.TALK).roomId("room")
                .email(sender.getEmail()).message("reviewed message").build();
        assertThat(chatSendApiFacade.messageSend(request).getStatusCode().value()).isEqualTo(403);
        verify(messageService, never()).save(any());
        verifyNoInteractions(producer, notificationService);
    }

    @Test
    void sendsStoredImagesOnceAcrossRetries() {
        String id = UUID.randomUUID().toString();
        ChatImageUpload upload = new ChatImageUpload(id, sender.getId(), room.getId(), LocalDateTime.now().plusHours(1));
        assertThat(upload.markReady(LocalDateTime.now())).isTrue();
        ChatMessage saved = ChatMessage.builder().id(id).room(room).member(sender)
                .type(MessageType.IMAGE).message("사진을 보냈습니다").build();
        when(uploads.lock(id)).thenReturn(upload);
        when(chatMessageImgService.findMessage(id)).thenReturn(List.of(
                ChatMessageImg.builder().messageId(id).imgSrc("https://images.example.test/stored.png").build()));
        when(messageService.findExisting(id)).thenReturn(Optional.empty()).thenReturn(Optional.of(saved));

        ChatMessageRequestDto request = ChatMessageRequestDto.builder().id(id).type(MessageType.IMAGE).roomId("room")
                .email(sender.getEmail()).list(List.of("https://images.example.test/unrelated.png")).build();
        assertThat(chatSendApiFacade.messageSend(request).getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(chatSendApiFacade.messageSend(request).getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(request.getList()).containsExactly("https://images.example.test/stored.png");
        verify(uploads).delete(upload);
        verify(messageService).save(any());
        verify(producer).sendMessage(request);
    }

    @Test
    void legacyDirectRoomRequiresInvite() {
        Member outsider = createMember(2L, "outsider@test.com");
        ChatRoom direct = ChatRoom.builder().id(2L).roomId("direct")
                .name(sender.getEmail() + " second@test.com").count(1L).build();
        when(roomService.findForUpdate("direct")).thenReturn(direct);
        when(memberService.findMember(outsider.getEmail())).thenReturn(outsider);
        when(roomMemberService.exist(sender, direct)).thenReturn(false, true);

        ChatMessageRequestDto denied = ChatMessageRequestDto.builder().type(MessageType.ENTER)
                .roomId("direct").email(outsider.getEmail()).build();
        ChatMessageRequestDto allowed = ChatMessageRequestDto.builder().type(MessageType.ENTER)
                .roomId("direct").email(sender.getEmail()).build();
        assertThat(chatSendApiFacade.messageSend(denied).getStatusCode().value()).isEqualTo(403);
        assertThat(chatSendApiFacade.messageSend(allowed).getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(chatSendApiFacade.messageSend(allowed).getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(direct.getCount()).isEqualTo(2L);
        verify(roomMemberService).save(sender, direct);
        verify(producer).sendMessage(allowed);
    }

    private Member createMember(Long id, String email) {
        return Member.builder().id(id).email(email).name("member" + id).role(Role.USER).build();
    }
}

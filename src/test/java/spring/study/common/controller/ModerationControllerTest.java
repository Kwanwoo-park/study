package spring.study.common.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import spring.study.board.controller.BoardApiController;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.facade.BoardApiFacade;
import spring.study.chat.controller.ChatApiController;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.facade.ChatApiFacade;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.reply.controller.ReplyApiController;
import spring.study.reply.dto.ReplyRequestDto;
import spring.study.reply.facade.ReplyApiFacade;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModerationControllerTest {
    @Mock private JwtManager jwtManager;
    @Mock private CommonApiFacade commonApiFacade;
    @Mock private ModerationFacade moderationFacade;
    @Mock private BoardApiFacade boardApiFacade;
    @Mock private ChatApiFacade chatApiFacade;
    @Mock private ReplyApiFacade replyApiFacade;
    @InjectMocks private BoardApiController boardController;
    @InjectMocks private ChatApiController chatController;
    @InjectMocks private ReplyApiController replyController;

    private final Member member = Member.builder().id(1L).role(Role.USER).build();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    void rejectedContentDoesNotReachBoardWrite() {
        BoardRequestDto dto = BoardRequestDto.builder().content("금칙어").build();
        when(jwtManager.requireMember()).thenReturn(member);
        when(moderationFacade.validate(dto.getContent(), member, response)).thenReturn(3);

        MockMultipartFile photo = new MockMultipartFile("file", "photo.png", "image/png", new byte[]{1});
        ResponseEntity<?> result = boardController.boardWriteAction(dto.getContent(), null, List.of(photo), null, false, null, 0, null, null, response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(result.getBody()).isEqualTo(Map.of("result", -3, "message", "금칙어를 사용하였습니다"));
        verifyNoInteractions(boardApiFacade);
    }

    @Test
    void forbiddenBoardUpdateDoesNotTriggerModeration() {
        BoardRequestDto dto = BoardRequestDto.builder().id(10L).content("금칙어").build();
        ResponseEntity<?> forbidden = ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("result", -1, "message", "본인 게시글만 수정할 수 있습니다"));
        when(jwtManager.requireMember()).thenReturn(member);
        doReturn(forbidden).when(boardApiFacade).validateUpdate(dto.getId(), member);

        assertThat(boardController.boardViewAction(dto, response)).isSameAs(forbidden);

        verifyNoInteractions(moderationFacade);
        verify(boardApiFacade, never()).update(dto, member);
    }

    @Test
    void blankReplyKeepsDistinctCreateAndEditResults() {
        ReplyRequestDto dto = ReplyRequestDto.builder().reply(" ").build();
        when(jwtManager.requireMember()).thenReturn(member);
        when(moderationFacade.validate(dto.getReply(), member, response)).thenReturn(-99);

        ResponseEntity<?> created = replyController.replyAPI(dto, response);
        ResponseEntity<?> edited = replyController.updateReply(7L, dto, response);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(edited.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(created.getBody()).isEqualTo(Map.of("result", -99, "message", "답글이 없습니다"));
        assertThat(edited.getBody()).isEqualTo(Map.of("result", -10, "message", "답글이 없습니다"));
        verify(replyApiFacade, never()).saveReply(dto, member);
        verify(replyApiFacade, never()).updateReply(7L, dto, member);
    }

    @Test
    void chatEditChecksAccessThenModerates() {
        ChatMessageRequestDto dto = ChatMessageRequestDto.builder().message("수정 내용").build();
        ResponseEntity<?> updated = ResponseEntity.ok(Map.of("result", "message-1"));
        when(jwtManager.requireMember()).thenReturn(member);
        when(moderationFacade.validate(dto.getMessage(), member, response)).thenReturn(0);
        doReturn(updated).when(chatApiFacade).updateMessage("message-1", dto, member);

        assertThat(chatController.updateMessage("message-1", dto, response)).isSameAs(updated);

        InOrder order = inOrder(chatApiFacade, moderationFacade);
        order.verify(chatApiFacade).validateMessageUpdate("message-1", member);
        order.verify(moderationFacade).validate(dto.getMessage(), member, response);
        order.verify(chatApiFacade).updateMessage("message-1", dto, member);
    }
}

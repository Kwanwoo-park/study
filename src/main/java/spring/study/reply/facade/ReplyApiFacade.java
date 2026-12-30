package spring.study.reply.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.comment.entity.Comment;
import spring.study.comment.service.CommentService;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.notification.service.NotificationService;
import spring.study.reply.dto.ReplyRequestDto;
import spring.study.reply.dto.ReplyResponseDto;
import spring.study.reply.entity.Reply;
import spring.study.reply.service.ReplyService;

import java.util.Map;

import static spring.study.common.web.BoardInteractionResponses.discussionPage;
import static spring.study.common.web.BoardInteractionResponses.forbiddenBoard;
import static spring.study.common.web.BoardInteractionResponses.forbiddenReply;

@Service
@RequiredArgsConstructor
public class ReplyApiFacade {
    private final CommentService commentService;
    private final ReplyService replyService;
    private final NotificationService notificationService;
    private final VisibilityAccessPolicy visibilityPolicy;

    @Transactional
    public ResponseEntity<?> saveReply(ReplyRequestDto dto, Member member) {
        Comment comment = commentService.findById(dto.getId());
        if (!visibilityPolicy.canViewBoard(comment.getBoard(), member)) {
            return forbiddenBoard();
        }

        Reply reply = replyService.save(dto, member, comment);
        notificationService.notifyDiscussion(comment.getMember(), member, comment.getBoard().getId(), comment.getId(), reply.getId());
        return ApiResponses.ok(Map.of("result", reply.getId()));
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> getList(Long id, Member member, int cursor, int limit) {
        Comment comment = commentService.findForDiscussion(id);
        if (!visibilityPolicy.canViewBoard(comment.getBoard(), member)) {
            return forbiddenBoard();
        }
        Page<ReplyResponseDto> page = replyService.getReplies(comment, cursor, limit);
        return discussionPage(member, cursor, limit, page.getTotalElements(), page.getContent());
    }

    public ResponseEntity<?> validateUpdate(Long id, Member member) {
        Reply target = replyService.findById(id);
        if (!VisibilityAccessPolicy.isOwnerOrAdmin(target.getMember(), member)) return forbiddenReply();
        if (!visibilityPolicy.canViewBoard(target.getComment().getBoard(), member)) return forbiddenBoard();
        return null;
    }

    public ResponseEntity<?> updateReply(Long id, ReplyRequestDto dto, Member member) {
        ResponseEntity<?> validation = validateUpdate(id, member);
        if (validation != null) return validation;
        return ApiResponses.ok(Map.of("result", replyService.update(id, dto.getReply())));
    }

    public ResponseEntity<?> deleteReply(Long id, Member member) {
        Reply target = replyService.findById(id);
        if (!VisibilityAccessPolicy.isOwnerOrAdmin(target.getMember(), member)) return forbiddenReply();
        replyService.deleteReply(id);
        return ApiResponses.ok(Map.of("result", id));
    }
}

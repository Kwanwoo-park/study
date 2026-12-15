package spring.study.reply.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.comment.entity.Comment;
import spring.study.comment.service.CommentService;
import spring.study.common.dto.PageView;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.reply.dto.ReplyRequestDto;
import spring.study.reply.dto.ReplyResponseDto;
import spring.study.reply.entity.Reply;
import spring.study.reply.service.ReplyService;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReplyFacade {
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
        Member otherMember = comment.getMember();
        Reply result = replyService.save(dto, member, comment);

        if (!member.getId().equals(otherMember.getId()))
            notificationService.createNotification(otherMember,
                    member.getName() + "님이 회원님의 댓글에 답글을 작성하였습니다",
                    Group.REPLY,
                    comment.getBoard().getId().toString(), comment.getId(), result.getId()
            ).addMember(otherMember);

        return ResponseEntity.ok(Map.of(
                "result", result.getId()
        ));
    }

    public ResponseEntity<?> getList(Long id, Member member, int cursor, int limit) {
        Comment comment = commentService.findById(id);
        if (!visibilityPolicy.canViewBoard(comment.getBoard(), member)) {
            return forbiddenBoard();
        }
        long totalCount = replyService.countReplies(comment);
        List<ReplyResponseDto> list = replyService.getReplies(comment, cursor, limit)
                .stream().map(ReplyResponseDto::new).toList();
        int nextCursor = PageView.nextCursor(cursor, limit, totalCount);

        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "member", member.getEmail(),
                "totalCount", totalCount,
                "nextCursor", nextCursor,
                "list", list
        ));
    }

    public ResponseEntity<?> validateUpdate(Long id, Member member) {
        Reply target = replyService.findById(id);
        if (!isOwnerOrAdmin(target, member)) return forbiddenReply();
        if (!visibilityPolicy.canViewBoard(target.getComment().getBoard(), member)) return forbiddenBoard();
        return null;
    }

    public ResponseEntity<?> updateReply(Long id, ReplyRequestDto dto, Member member) {
        ResponseEntity<?> validation = validateUpdate(id, member);
        if (validation != null) return validation;
        return ResponseEntity.ok(Map.of("result", replyService.update(id, dto.getReply())));
    }

    public ResponseEntity<?> deleteReply(Long id, Member member) {
        Reply target = replyService.findById(id);
        if (!isOwnerOrAdmin(target, member)) return forbiddenReply();
        replyService.deleteReply(id);
        return ResponseEntity.ok(Map.of("result", id));
    }

    private boolean isOwnerOrAdmin(Reply reply, Member member) {
        return member.getRole() == Role.ADMIN
                || (reply.getMember() != null && reply.getMember().getId().equals(member.getId()));
    }

    private ResponseEntity<?> forbiddenReply() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "result", -403L,
                "message", "본인이 작성한 답글만 수정하거나 삭제할 수 있습니다"
        ));
    }

    private ResponseEntity<?> forbiddenBoard() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "result", -403L,
                "message", "접근할 수 없는 게시글입니다"
        ));
    }

}

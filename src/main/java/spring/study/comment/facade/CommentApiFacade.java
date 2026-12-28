package spring.study.comment.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.comment.dto.CommentListResponseDto;
import spring.study.comment.dto.CommentRequestDto;
import spring.study.comment.entity.Comment;
import spring.study.comment.service.CommentService;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.reply.service.ReplyService;

import java.util.List;
import java.util.Map;

import static spring.study.common.web.BoardInteractionResponses.discussionPage;
import static spring.study.common.web.BoardInteractionResponses.forbiddenBoard;
import static spring.study.common.web.BoardInteractionResponses.forbiddenComment;

@Service
@RequiredArgsConstructor
public class CommentApiFacade {
    private final CommentService commentService;
    private final BoardService boardService;
    private final NotificationService notificationService;
    private final ReplyService replyService;
    private final VisibilityAccessPolicy visibilityPolicy;

    @Transactional
    public ResponseEntity<?> saveComment(CommentRequestDto dto, Member member) {
        Board board = boardService.findById(dto.getId());

        if (!visibilityPolicy.canViewBoard(board, member)) {
            return forbiddenBoard();
        }

        Member otherMember = board.getMember();

        dto.setBoard(board);
        dto.setMember(member);

        Comment comment = commentService.save(dto.toEntity());

        if (!member.getId().equals(otherMember.getId()))
            notificationService.createNotification(otherMember,
                    member.getName() + "님이 게시물에 댓글을 작성하였습니다",
                    Group.COMMENT,
                    board.getId().toString(), comment.getId(), null
            ).addMember(otherMember);

        return ResponseEntity.ok(Map.of(
                "result", comment.getId()
        ));
    }

    public ResponseEntity<?> validateUpdate(Long id, Member member) {
        Comment target = commentService.findById(id);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(target.getMember(), member)) {
            return forbiddenComment();
        }

        if (!visibilityPolicy.canViewBoard(target.getBoard(), member)) {
            return forbiddenBoard();
        }

        return null;
    }

    public ResponseEntity<?> updateComment(CommentRequestDto dto, Member member) {
        ResponseEntity<?> validation = validateUpdate(dto.getId(), member);

        if (validation != null)
            return validation;

        return ResponseEntity.ok(Map.of(
                "result", commentService.updateComments(dto.getId(), dto.getComments())
        ));
    }

    public ResponseEntity<?> deleteComment(Long id, CommentRequestDto dto, Member member) {
        Long commentId = dto != null && dto.getId() != null ? dto.getId() : id;
        Comment comment = commentService.findById(commentId);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(comment.getMember(), member)) {
            return forbiddenComment();
        }

        if (member.getRole() != Role.ADMIN && (comment.getBoard() == null || !comment.getBoard().getId().equals(id))) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "result", -10L,
                    "message", "게시글과 댓글 정보가 일치하지 않습니다"
            ));
        }

        replyService.deleteByComments(List.of(comment));
        commentService.deleteById(commentId);

        return ResponseEntity.ok(Map.of(
                "result", commentId
        ));
    }

    public ResponseEntity<?> getList(Long boardId, Member member, int cursor, int limit) {
        Board board = boardService.findById(boardId);

        if (!visibilityPolicy.canViewBoard(board, member)) {
            return forbiddenBoard();
        }

        long totalCount = commentService.countComments(board);
        List<CommentListResponseDto> list = commentService.getComments(board, cursor, limit);
        return discussionPage(member, cursor, limit, totalCount, list);
    }
}

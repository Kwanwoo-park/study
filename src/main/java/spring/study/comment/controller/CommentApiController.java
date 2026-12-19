package spring.study.comment.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.comment.dto.CommentRequestDto;
import spring.study.comment.facade.CommentFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ModeratedContent;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/comment")
public class CommentApiController {
    private final JwtManager jwtManager;
    private final CommentFacade commentFacade;
    private final ModerationFacade moderationFacade;

    @PostMapping("")
    public ResponseEntity<?> commentAction(@RequestBody CommentRequestDto commentRequestDto, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        var rejection = ModeratedContent.COMMENT.rejectionFor(
                moderationFacade.validate(commentRequestDto.getComments(), member, response));
        if (rejection != null) return rejection;

        return commentFacade.saveComment(commentRequestDto, member);
    }

    @GetMapping("/list")
    public ResponseEntity<?> getCommentList(
            @RequestParam Long id,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return commentFacade.getList(id, member, cursor, limit);
    }

    @PatchMapping("/update")
    public ResponseEntity<?> commentUpdate(@RequestBody CommentRequestDto commentRequestDto, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        ResponseEntity<?> permission = commentFacade.validateUpdate(commentRequestDto.getId(), member);
        if (permission != null) return permission;

        var rejection = ModeratedContent.COMMENT.rejectionFor(
                moderationFacade.validate(commentRequestDto.getComments(), member, response));
        if (rejection != null) return rejection;

        return commentFacade.updateComment(commentRequestDto, member);
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> commentDelete(
            @RequestParam Long id,
            @RequestBody(required = false) CommentRequestDto commentRequestDto,
            HttpServletRequest request) {
        Member member = jwtManager.requireMember();
        return commentFacade.deleteComment(id, commentRequestDto, member, request);
    }
}

package spring.study.reply.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ModeratedContent;
import spring.study.member.entity.Member;
import spring.study.reply.dto.ReplyRequestDto;
import spring.study.reply.facade.ReplyApiFacade;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/reply")
public class ReplyApiController {
    private final JwtManager jwtManager;
    private final ReplyApiFacade replyApiFacade;
    private final ModerationFacade moderationFacade;

    @PostMapping("")
    public ResponseEntity<?> replyAPI(@RequestBody ReplyRequestDto replyRequestDto, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        ResponseEntity<?> rejection = ModeratedContent.NEW_REPLY.rejectionFor(
                moderationFacade.validate(replyRequestDto.getReply(), member, response));
        if (rejection != null) return rejection;

        return replyApiFacade.saveReply(replyRequestDto, member);
    }

    @GetMapping("/list")
    public ResponseEntity<?> getReply(
            @RequestParam Long id,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return replyApiFacade.getList(id, member, cursor, limit);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> updateReply(
            @PathVariable Long id,
            @RequestBody ReplyRequestDto replyRequestDto,
            HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        ResponseEntity<?> permission = replyApiFacade.validateUpdate(id, member);
        if (permission != null) return permission;

        ResponseEntity<?> rejection = ModeratedContent.REPLY_EDIT.rejectionFor(
                moderationFacade.validate(replyRequestDto.getReply(), member, response));
        if (rejection != null) return rejection;

        return replyApiFacade.updateReply(id, replyRequestDto, member);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteReply(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return replyApiFacade.deleteReply(id, member);
    }
}

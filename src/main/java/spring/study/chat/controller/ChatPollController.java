package spring.study.chat.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.dto.ChatPollRequest;
import spring.study.chat.dto.ChatPollVoteRequest;
import spring.study.chat.facade.ChatPollApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/polls")
public class ChatPollController {
    private final ChatPollApiFacade polls;
    private final JwtManager jwtManager;

    @GetMapping
    public ResponseEntity<?> list(@PathVariable String roomId) {
        Member member = jwtManager.requireMember();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(polls.list(roomId, member));
    }

    @PostMapping
    public ResponseEntity<?> create(@PathVariable String roomId, @RequestBody ChatPollRequest poll) {
        Member member = jwtManager.requireMember();
        polls.create(roomId, poll, member);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{pollId}/vote")
    public ResponseEntity<?> vote(
            @PathVariable String roomId,
            @PathVariable Long pollId,
            @RequestBody ChatPollVoteRequest vote) {
        Member member = jwtManager.requireMember();
        polls.vote(roomId, pollId, vote.optionIndex(), member);
        return ResponseEntity.noContent().build();
    }
}

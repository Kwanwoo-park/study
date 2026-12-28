package spring.study.follow.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.follow.facade.FollowApiFacade;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/follow")
public class FollowApiController {
    private final JwtManager jwtManager;
    private final FollowApiFacade followFacade;

    @GetMapping("/follower")
    public ResponseEntity<?> getFollowerList(
            @RequestParam String email,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return followFacade.getFollower(email, member, cursor, limit);
    }

    @GetMapping("/following")
    public ResponseEntity<?> getFollowingList(
            @RequestParam String email,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit) {
        Member member = jwtManager.requireMember();
        return followFacade.getFollowing(email, member, cursor, limit);
    }

    @PostMapping("")
    public ResponseEntity<?> memberFollow(@RequestBody MemberRequestDto memberRequestDto) {
        Member member = jwtManager.requireMember();
        return followFacade.follow(memberRequestDto, member);
    }

    @DeleteMapping("")
    public ResponseEntity<?> memberUnfollow(@RequestBody MemberRequestDto memberRequestDto) {
        Member member = jwtManager.requireMember();
        return followFacade.unfollow(memberRequestDto, member);
    }
}

package spring.study.follow.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import spring.study.common.component.BusinessResponse;
import spring.study.common.dto.PageView;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.follow.dto.FollowResponseDto;
import spring.study.follow.entity.Follow;
import spring.study.follow.service.FollowService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class FollowFacade {
    private final MemberService memberService;
    private final FollowService followService;
    private final NotificationService notificationService;
    private final VisibilityAccessPolicy visibilityPolicy;

    public ResponseEntity<?> getFollower(String email, Member member, int cursor, int limit) {
        return list(email, member, cursor, limit, Direction.FOLLOWERS);
    }

    public ResponseEntity<?> getFollowing(String email, Member member, int cursor, int limit) {
        return list(email, member, cursor, limit, Direction.FOLLOWING);
    }

    private ResponseEntity<?> list(String email, Member viewer, int cursor, int limit, Direction direction) {
        if (email == null || email.isBlank()) return badRequest("이메일이 전달되지 않았습니다");

        Member target = memberService.findMember(email);
        if (!visibilityPolicy.canViewMember(target, viewer)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "result", -1L, "message", "비공개 회원은 본인만 조회할 수 있습니다."
            ));
        }

        long total;
        List<Follow> rows;
        if (direction == Direction.FOLLOWERS) {
            total = followService.countVisibleFollowers(target, viewer);
            rows = followService.getVisibleFollowers(target, viewer, cursor, limit);
        } else {
            total = followService.countVisibleFollowing(target, viewer);
            rows = followService.getVisibleFollowing(target, viewer, cursor, limit);
        }

        Set<Long> following = new HashSet<>();
        for (Follow link : followService.findByFollower(viewer)) {
            following.add(link.getFollowing().getId());
        }
        Map<Long, Boolean> flags = new HashMap<>();
        for (Follow row : rows) {
            Member profile = direction == Direction.FOLLOWERS ? row.getFollower() : row.getFollowing();
            flags.put(row.getId(), following.contains(profile.getId()));
        }
        return ResponseEntity.ok(Map.of(
                direction == Direction.FOLLOWERS ? "follower" : "following", rows.stream().map(FollowResponseDto::new).toList(),
                "follow", flags,
                "email", viewer.getEmail(),
                "totalCount", total,
                "nextCursor", PageView.nextCursor(cursor, limit, total),
                "result", 10L
        ));
    }

    private enum Direction { FOLLOWERS, FOLLOWING }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResponseEntity<?> follow(MemberRequestDto dto, Member member) {
        return setFollowing(dto.getEmail(), member, true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResponseEntity<?> unfollow(MemberRequestDto dto, Member member) {
        return setFollowing(dto.getEmail(), member, false);
    }

    private ResponseEntity<?> setFollowing(String email, Member member, boolean following) {
        if (email == null || email.isBlank()) return badRequest("이메일이 입력되지 않았습니다");

        Member target = memberService.findMember(email);
        if (member.getId().equals(target.getId())) return badRequest("동일인입니다");
        // Reciprocal follows take the same lock order. Read the link only after both locks are held.
        long actorId = member.getId(), targetId = target.getId();
        memberService.findByIdForUpdate(Math.min(actorId, targetId)).orElseThrow();
        memberService.findByIdForUpdate(Math.max(actorId, targetId)).orElseThrow();
        Follow link = followService.findFollow(member, target);
        if (following && link == null) {
            link = followService.save(member, target);
            notificationService.createNotification(target, member.getName() + "님이 팔로우하기 시작하였습니다", Group.FOLLOW).addMember(target);
        } else if (!following && link != null) {
            followService.delete(link);
        }
        return ResponseEntity.ok(Map.of("result", following ? link.getId() : 1L, "following", following));
    }

    private ResponseEntity<?> badRequest(String message) {
        return BusinessResponse.INVALID_INPUT.expected(ResponseEntity.badRequest().body(Map.of("result", -10L, "message", message)));
    }
}

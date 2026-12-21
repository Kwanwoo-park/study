package spring.study.common.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.component.BoardPurchases;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.follow.repository.FollowRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VisibilityAccessPolicy {
    private final FollowRepository followRepository;
    private final BoardPurchases purchases;

    public boolean canViewMember(Member target, Member viewer) {
        return target != null && viewer != null
                && (target.getVisibility() == CommonVisibility.PUBLIC || isOwnerOrFollower(viewer, target));
    }

    public boolean canPreviewBoard(Board board, Member viewer) {
        return board != null && viewer != null
                && (board.getVisibility() == CommonVisibility.PUBLIC || isOwnerOrFollower(viewer, board.getMember()));
    }

    public boolean isLocked(Board board, Member viewer) {
        return board.isPaid() && !sameMember(board.getMember(), viewer)
                && (viewer == null || purchases.receipt(viewer, board.getId()).isEmpty());
    }

    public boolean canViewBoard(Board board, Member viewer) {
        return canPreviewBoard(board, viewer) && !isLocked(board, viewer);
    }

    public enum BoardScope { DENIED, PUBLIC_ONLY, INCLUDING_PRIVATE }

    /** A public profile or post still needs a separate decision about the author's other posts. */
    public BoardScope boardScope(Member author, Member viewer, CommonVisibility visibility) {
        if (author == null || viewer == null) return BoardScope.DENIED;
        if (isOwnerOrFollower(viewer, author)) return BoardScope.INCLUDING_PRIVATE;
        return visibility == CommonVisibility.PUBLIC ? BoardScope.PUBLIC_ONLY : BoardScope.DENIED;
    }

    private boolean isOwnerOrFollower(Member viewer, Member author) {
        if (viewer.getId() == null || author == null || author.getId() == null) return false;
        return sameMember(author, viewer) || followRepository.existsByFollowerAndFollowing(viewer, author);
    }

    public static boolean isOwnerOrAdmin(Member author, Member actor) {
        return actor != null && (actor.getRole() == Role.ADMIN || sameMember(author, actor));
    }

    private static boolean sameMember(Member first, Member second) {
        return first != null && second != null && first.getId() != null && first.getId().equals(second.getId());
    }
}

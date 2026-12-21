package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.board.component.BoardCleanup;
import spring.study.board.service.BoardService;
import spring.study.bookreview.service.BookReviewService;
import spring.study.comment.service.CommentService;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.notification.service.NotificationService;
import spring.study.reply.service.ReplyService;

@Component
@RequiredArgsConstructor
public class CommunityCleanup {
    private final BoardService boardService;
    private final BoardCleanup boardCleanup;
    private final CommentService commentService;
    private final ReplyService replyService;
    private final FollowService followService;
    private final FavoriteService favoriteService;
    private final BookReviewService bookReviewService;
    private final NotificationService notificationService;

    public void removePostDependencies(Member member) {
        boardService.allForCleanup(member).forEach(boardCleanup::removeDependencies);
    }

    public void removeCommunityActivity(Member member) {
        bookReviewService.deleteByAuthor(member);
        notificationService.deleteByMember(member);
        favoriteService.deleteByMember(member);
        replyService.deleteByComments(member.getComment());
        replyService.deleteReply(member);
        commentService.deleteByMember(member);
        boardService.deleteByMember(member);
        followService.deleteByFollower(member);
        followService.deleteByFollowing(member);
    }
}

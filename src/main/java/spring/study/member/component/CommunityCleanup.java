package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.bookreview.service.BookReviewService;
import spring.study.comment.service.CommentService;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.notification.service.NotificationService;
import spring.study.reply.service.ReplyService;

@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class CommunityCleanup {
    private final BoardService boardService;
    private final BoardImgService boardImgService;
    private final CommentService commentService;
    private final ReplyService replyService;
    private final FollowService followService;
    private final FavoriteService favoriteService;
    private final BookReviewService bookReviewService;
    private final NotificationService notificationService;
    private final ImageS3Service imageS3Service;

    public void removePostDependencies(Member member) {
        for (Board board : boardService.allForCleanup(member)) {
            imageS3Service.deleteImage(board.getImg());
            boardImgService.deleteBoard(board);
            favoriteService.deleteByBoard(board);
            replyService.deleteByComments(board.getComment());
            commentService.deleteComment(board);
        }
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

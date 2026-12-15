package spring.study.member.facade;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.service.AccountService;
import spring.study.appeal.service.AppealService;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.bookreview.service.BookReviewService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.collection.entity.Collection;
import spring.study.collection.service.CollectionService;
import spring.study.comment.service.CommentService;
import spring.study.common.component.TransactionRunner;
import spring.study.diary.entity.Diary;
import spring.study.diary.entity.DiaryImage;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.jwt.component.LoginSessions;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.memo.service.MemoService;
import spring.study.notification.service.NotificationService;
import spring.study.reply.service.ReplyService;
import spring.study.report.service.ReportService;
import spring.study.sanction.service.MemberSanctionService;
import spring.study.todo.service.TodoService;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MemberWithdrawalFacade {
    private final LoginSessions sessions;
    private final MemberService memberService;
    private final BoardService boardService;
    private final BoardImgService boardImgService;
    private final CommentService commentService;
    private final ReplyService replyService;
    private final FollowService followService;
    private final FavoriteService favoriteService;
    private final ChatRoomMemberService roomMemberService;
    private final ChatMessageService messageService;
    private final CollectionService collectionService;
    private final AccountService accountService;
    private final NotificationService notificationService;
    private final ReportService reportService;
    private final AppealService appealService;
    private final BookReviewService bookReviewService;
    private final ImageS3Service imageS3Service;
    private final TransactionRunner transactions;
    private final TodoService todoService;
    private final MemoService memoService;
    private final DiaryService diaryService;
    private final DiaryImageService diaryImageService;
    private final MemberSanctionService sanctions;

    public ResponseEntity<?> withdraw(Member member, HttpServletRequest request, HttpServletResponse response) {
        ResponseEntity<?> result = transactions.write(() -> deleteMember(member));

        sessions.endWeb(request, response);

        return result;
    }

    private ResponseEntity<?> deleteMember(Member member) {
        removeMemberData(member);

        return ResponseEntity.ok(Map.of("result", member.getId()));
    }

    @Transactional
    public ResponseEntity<?> deleteMember(String email) {
        return deleteMember(memberService.findMember(email));
    }

    private void removeMemberData(Member member) {
        // JWT authentication supplies a Redis-backed detached principal. Load
        // the managed aggregate only for this account-deletion operation,
        // which needs the member's lazy associations.
        Member managedMember = memberService.findById(member.getId());

        accountService.deleteByMember(managedMember);
        removePostDependencies(managedMember);
        removeModerationHistory(managedMember);
        removeCommunityActivity(managedMember);
        removeChatHistory(managedMember);
        removePersonalContent(managedMember);

        imageS3Service.deleteImage(managedMember.getProfile());
        memberService.deleteById(managedMember.getId());
    }

    private void removePostDependencies(Member member) {
        for (Board board : member.getBoard()) {
            imageS3Service.deleteImage(board.getImg());
            boardImgService.deleteBoard(board);
            favoriteService.deleteByBoard(board);
            replyService.deleteByComments(board.getComment());
            commentService.deleteComment(board);
        }
    }

    private void removeModerationHistory(Member member) {
        appealService.detachSanctions(member);
        appealService.deleteByMember(member);
        sanctions.deleteRelatedSanctions(member);
        reportService.deleteByReporter(member);
    }

    private void removeCommunityActivity(Member member) {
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

    private void removeChatHistory(Member member) {
        roomMemberService.subCount(member);
        messageService.deleteByMember(member);
        roomMemberService.delete(member);
    }

    private void removePersonalContent(Member member) {
        List<String> collectionImages = collectionService.findByMember(member).stream()
                .map(Collection::getImgSrc)
                .toList();
        imageS3Service.deleteImgSrc(collectionImages);
        collectionService.deleteByMember(member);
        removeDiaries(member);
        todoService.deleteByMember(member);
        memoService.deleteByMember(member);
    }

    private void removeDiaries(Member member) {
        for (Diary diary : member.getDiaries()) {
            imageS3Service.deleteImgSrc(diary.getImages().stream().map(DiaryImage::getImageUrl).toList());
            diaryImageService.deleteByDiary(diary);
        }
        diaryService.deleteByMember(member);
    }
}

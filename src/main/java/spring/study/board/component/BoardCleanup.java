package spring.study.board.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardImgService;
import spring.study.comment.service.CommentService;
import spring.study.favorite.service.FavoriteService;
import spring.study.reply.service.ReplyService;

@Component
@RequiredArgsConstructor
public class BoardCleanup {
    private final FavoriteService favorites;
    private final ReplyService replies;
    private final CommentService comments;
    private final ImageS3Service storage;
    private final BoardImgService images;

    /** The caller deletes the post itself after its remaining references have been cleared. */
    public void removeDependencies(Board board) {
        favorites.deleteByBoard(board);
        replies.deleteByComments(board.getComment());
        comments.deleteComment(board);
        storage.deleteImage(board.getImg());
        images.deleteBoard(board);
    }
}

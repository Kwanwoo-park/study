package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class BoardBookmarkApiFacade {
    private final BoardBookmarkService bookmarks;
    private final BoardService boards;
    private final VisibilityAccessPolicy visibilityPolicy;

    public ResponseEntity<?> save(Long boardId, Member member) {
        Board board = boards.findById(boardId);
        if (!visibilityPolicy.canPreviewBoard(board, member)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "볼 수 없는 게시글입니다.");
        }
        try {
            bookmarks.save(member, board);
        } catch (DataIntegrityViolationException exception) {
            if (!bookmarks.contains(member, boardId)) throw exception;
        }
        return ApiResponses.ok(Map.of("saved", true));
    }

    public ResponseEntity<?> list(Member member, int page) {
        Page<BoardBookmarkDto> saved = bookmarks.list(member, page);
        return ApiResponses.ok(Map.of("entries", saved.getContent(), "hasNext", saved.hasNext()));
    }

    public ResponseEntity<?> delete(Long boardId, Member member) {
        bookmarks.delete(member, boardId);
        return ApiResponses.ok(Map.of("saved", false));
    }
}

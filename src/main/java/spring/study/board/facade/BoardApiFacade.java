package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import spring.study.board.component.BoardCleanup;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.component.BoardPublisher;
import spring.study.board.dto.BoardCursor;
import spring.study.board.dto.BoardFeedPage;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.comment.service.CommentService;
import spring.study.common.component.BusinessResponse;
import spring.study.common.component.ImageFiles;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.service.VisibilityAccessPolicy.BoardScope;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.favorite.service.FavoriteService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardApiFacade {
    private final MemberService memberService;
    private final BoardService boardService;
    private final BoardDetailReader details;
    private final CommentService commentService;
    private final FavoriteService favoriteService;
    private final VisibilityAccessPolicy visibilityPolicy;
    private final BoardBookmarkService bookmarkService;
    private final BoardPublisher publisher;
    private final BoardCleanup cleanup;

    public ResponseEntity<?> sharedPreviews(List<Long> ids, Member viewer) {
        if (ids.isEmpty() || ids.size() > 100) {
            return ApiResponses.badRequest(Map.of("message", "게시글은 한 번에 1~100개까지 조회할 수 있습니다."));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(boardService.sharedPreviews(ids, viewer));
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> load(int cursor, int limit, String before, Member member) {
        return feed(boardService.homeFeed(member, BoardCursor.parse(cursor, limit, before)), member);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> search(int page, int limit, String query, boolean savedOnly, Member member) {
        String keyword = query.strip();
        if (keyword.length() > 255) return inputError("검색어는 255자 이내로 입력해 주세요.");
        BoardCursor cursor = BoardCursor.parse(page, limit, null);
        return feed(boardService.searchFeed(member, keyword, savedOnly, cursor.page(), cursor.limit()), member);
    }

    private ResponseEntity<?> feed(BoardFeedPage page, Member member) {
        List<Long> ids = page.boards().stream().filter(b -> !b.isLocked()).map(BoardResponseDto::getId).toList();
        FavoriteService.Summary favorites = favoriteService.summarize(member, ids);
        Map<String, Object> data = page.response();
        data.put("reaction", favorites.mine());
        data.put("like", favorites.liked());
        data.put("like_count", favorites.counts());
        data.put("bookmarkedIds", bookmarkService.findSavedIds(member, page.ids()));
        data.put("comment_count", commentService.countByBoardIds(ids));
        data.put("email", member.getEmail());
        return ApiResponses.ok(data);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> loadMemberBoards(int cursor, int limit, String before, String email, Member loginMember) {
        Member author = memberService.findMember(email);
        if (author == null) return forbiddenVisibility();
        BoardScope scope = visibilityPolicy.boardScope(author, loginMember, author.getVisibility());
        if (scope == BoardScope.DENIED) return forbiddenVisibility();

        BoardFeedPage page = boardService.profileFeed(author, loginMember, scope == BoardScope.INCLUDING_PRIVATE,
                BoardCursor.parse(cursor, limit, before));
        return ApiResponses.ok(page.response());
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> detail(Long id, Member member) {
        try {
            Optional<BoardDetailReader.Detail> found = details.find(id, member);
            if (found.isEmpty()) {
                return ApiResponses.status(HttpStatus.NOT_FOUND, Map.of(
                        "result", -1, "message", "존재하지 않는 게시글"));
            }
            BoardDetailReader.Detail detail = found.get();
            return ApiResponses.ok(Map.of(
                    "isAdmin", member.getRole() == Role.ADMIN,
                    "board", detail.board(),
                    "like", detail.liked(),
                    "reaction", detail.reaction(),
                    "bookmarked", detail.bookmarked(),
                    "like_count", detail.favoriteCount(),
                    "comment_count", detail.commentCount(),
                    "email", member.getEmail(),
                    "previous", detail.neighbors().previous(),
                    "next", detail.neighbors().next()
            ));
        } catch (AccessDeniedException denied) {
            return forbiddenVisibility();
        }
    }

    public Long publishedId(Member member, String publishId) {
        return boardService.publishedId(member, publishId);
    }

    public ResponseEntity<?> write(BoardRequestDto dto, List<MultipartFile> files, Member member) {
        Long existing = publishedId(member, dto.getPublishId());
        if (existing != null) return ApiResponses.ok(Map.of("result", existing));
        String problem = switch (ImageFiles.checkPhotos(files)) {
            case EMPTY -> "사진을 한 장 이상 첨부해 주세요.";
            case TOO_MANY -> "사진은 최대 10장까지 첨부할 수 있습니다.";
            case UNSUPPORTED -> "읽을 수 있는 JPG, JPEG, PNG 또는 GIF 사진을 첨부해 주세요.";
            case OK -> null;
        };
        if (problem != null) return inputError(problem);

        try {
            return ApiResponses.ok(Map.of("result", publisher.publish(dto, files, member)));
        } catch (BusinessStateException invalid) {
            return inputError(invalid.getMessage());
        } catch (SdkException failure) {
            if (failure instanceof S3Exception s3) {
                log.error("게시글 사진 S3 저장 실패 (HTTP {}, {})", s3.statusCode(),
                        s3.awsErrorDetails() == null ? "S3Exception" : s3.awsErrorDetails().errorCode());
            } else {
                log.error("게시글 사진 S3 요청 실패 ({})", failure.getClass().getSimpleName());
            }
            return ApiResponses.status(HttpStatus.INTERNAL_SERVER_ERROR, Map.of(
                    "result", -500, "message", "게시글 사진을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요."
            ));
        } catch (IOException | RuntimeException failure) {
            log.error("게시글과 사진을 저장하지 못했습니다", failure);
            return ApiResponses.status(HttpStatus.INTERNAL_SERVER_ERROR, Map.of(
                    "result", -500, "message", "게시글을 저장하지 못했습니다. 다시 시도해 주세요."
            ));
        }
    }

    private ResponseEntity<?> inputError(String message) {
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of("result", -99, "message", message)));
    }

    public ResponseEntity<?> validateUpdate(Long id, Member member) {
        Board board = boardService.findById(id);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(board.getMember(), member)) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "result", -1,
                    "message", "본인 게시글만 수정할 수 있습니다"
            ));
        }

        return null;
    }

    public ResponseEntity<?> update(BoardRequestDto dto, Member member) {
        ResponseEntity<?> validation = validateUpdate(dto.getId(), member);
        if (validation != null)
            return validation;

        return ApiResponses.ok(Map.of(
                "result", boardService.updateBoard(dto.getId(), dto.getContent(), dto.getVisibility())
        ));
    }

    @Transactional
    public ResponseEntity<?> deleteBoard(Long boardId, Member member) {
        Board board = boardService.findById(boardId);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(board.getMember(), member))
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "result", -1,
                    "message", "본인 게시글만 지울 수 있습니다"
            ));

        if (board.getMember().getId().equals(member.getId())) {
            board.setPublication("TRASH");
            boardService.indexChanged(board);
            board.setReleaseAt(spring.study.common.time.ServiceTime.now().plusDays(30));
        } else {
            purge(board);
        }

        return ApiResponses.ok(Map.of(
                "result", 1L,
                "email", member.getEmail()
        ));
    }

    @Transactional
    public void purge(Board board) {
        cleanup.removeDependencies(board);
        boardService.deletePermanently(board);
    }

    private ResponseEntity<?> forbiddenVisibility() {
        return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                "result", -1,
                "message", "비공개 설정으로 조회할 수 없습니다."
        ));
    }

}

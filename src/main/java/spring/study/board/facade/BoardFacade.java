package spring.study.board.facade;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.comment.service.CommentService;
import spring.study.common.component.ImageFiles;
import spring.study.common.component.TransactionRunner;
import spring.study.common.dto.PageView;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.reply.service.ReplyService;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardFacade {
    private final MemberService memberService;
    private final BoardService boardService;
    private final ReplyService replyService;
    private final FollowService followService;
    private final CommentService commentService;
    private final BoardImgService boardImgService;
    private final FavoriteService favoriteService;
    private final ImageS3Service imageS3Service;
    private final VisibilityAccessPolicy visibilityPolicy;
    private final BoardBookmarkService bookmarkService;
    private final TransactionRunner transactions;

    public ResponseEntity<?> sharedPreviews(List<Long> ids, Member viewer) {
        if (ids.isEmpty() || ids.size() > 100) {
            return ResponseEntity.badRequest().body(Map.of("message", "게시글은 한 번에 1~100개까지 조회할 수 있습니다."));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(boardService.sharedPreviews(ids, viewer));
    }

    public ResponseEntity<?> load(int cursor, int limit, Member member) {
        List<Member> memberList = followService.getMemberList(member);

        List<Board> list = boardService.getBoard(cursor, limit, memberList);
        long totalCount = boardService.countByMembers(memberList);
        int nextCursor = PageView.nextCursor(cursor, limit, totalCount);

        return feed(list, nextCursor, totalCount, member);
    }

    public ResponseEntity<?> search(int page, int limit, String query, boolean savedOnly, Member member) {
        String keyword = query.strip();
        if (keyword.length() > 255) return photoError("검색어는 255자 이내로 입력해 주세요.");
        int size = Math.max(1, Math.min(limit, 50));
        var results = boardService.search(member, keyword, savedOnly, Math.max(0, page), size);
        return feed(results.getContent(), results.hasNext() ? results.getNumber() + 2 : 0, null, member);
    }

    private ResponseEntity<?> feed(List<Board> list, int nextCursor, Long totalCount, Member member) {
        Map<String, Object> data = new HashMap<>(Map.of(
                "boards", list.stream().map(BoardResponseDto::new).toList(),
                "nextCursor", nextCursor,
                "like", checkFavorite(list, member),
                "bookmarkedIds", bookmarkService.findSavedIds(member, list.stream().map(Board::getId).toList()),
                "like_count", favoriteService.countFavorites(list),
                "comment_count", commentService.countComments(list),
                "email", member.getEmail(),
                "result", 10L
        ));
        if (totalCount != null) data.put("totalCount", totalCount);
        return ResponseEntity.ok(data);
    }

    public ResponseEntity<?> loadMemberBoards(int cursor, int limit, String email, Member loginMember) {
        Member targetMember = memberService.findMember(email);

        if (!visibilityPolicy.canViewMember(targetMember, loginMember)) {
            return forbiddenVisibility();
        }

        boolean includePrivate = isOwnerOrFollower(loginMember, targetMember);
        List<BoardResponseDto> list = boardService.getBoardByMember(cursor, limit, targetMember, includePrivate)
                .stream()
                .map(BoardResponseDto::new)
                .toList();
        long totalCount = boardService.countByMember(targetMember, includePrivate);
        int nextCursor = PageView.nextCursor(cursor, limit, totalCount);

        return ResponseEntity.ok(Map.of(
                "boards", list,
                "totalCount", totalCount,
                "nextCursor", nextCursor,
                "result", 10L
        ));
    }

    public ResponseEntity<?> detail(Long id, Member member) {
        if (!boardService.existBoard(id)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "result", -1,
                    "message", "존재하지 않는 게시글"
            ));
        }

        Board board = boardService.findById(id);
        boolean includePrivate = isOwnerOrFollower(member, board.getMember());

        if (!visibilityPolicy.canViewBoard(board, member, includePrivate)) {
            return forbiddenVisibility();
        }

        long[] ids = boardService.getBoardIdList(id, board.getMember(), includePrivate);

        return ResponseEntity.ok(Map.of(
                "result", 10,
                "board", new BoardResponseDto(board),
                "like", favoriteService.existFavorite(member, board),
                "bookmarked", bookmarkService.contains(member, id),
                "like_count", favoriteService.countFavorites(board),
                "comment_count", commentService.countComments(board),
                "email", member.getEmail(),
                "previous", ids[0],
                "next", ids[1]
        ));
    }

    public Long publishedId(Member member, String publishId) {
        return boardService.publishedId(member, publishId);
    }

    public ResponseEntity<?> write(BoardRequestDto dto, List<MultipartFile> files, Member member) {
        Long existing = publishedId(member, dto.getPublishId());
        if (existing != null) return ResponseEntity.ok(Map.of("result", existing));
        if (files == null || files.isEmpty() || files.stream().anyMatch(MultipartFile::isEmpty)) {
            return photoError("사진을 한 장 이상 첨부해 주세요.");
        }
        ImageFiles.Check check = ImageFiles.check(files);
        if (check == ImageFiles.Check.TOO_MANY) return photoError("사진은 최대 10장까지 첨부할 수 있습니다.");
        if (check != ImageFiles.Check.OK || !files.stream().allMatch(this::isPhoto)) {
            return photoError("읽을 수 있는 JPG, JPEG, PNG 또는 GIF 사진을 첨부해 주세요.");
        }

        List<String> keys = new ArrayList<>(files.size());
        List<String> urls = new ArrayList<>(files.size());
        Long boardId;
        try {
            for (MultipartFile file : files) {
                String key = "board-" + UUID.randomUUID() + "." + StringUtils.getFilenameExtension(file.getOriginalFilename());
                keys.add(key);
                urls.add(imageS3Service.uploadImageToS3(file, key));
            }
            boardId = transactions.write(() -> saveWithPhotos(dto, member, urls));
        } catch (IOException | RuntimeException failure) {
            for (String key : keys) {
                try {
                    imageS3Service.deleteImage(key);
                } catch (RuntimeException cleanupFailure) {
                    if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                }
            }
            if (failure instanceof DataIntegrityViolationException && dto.getPublishId() != null) {
                Long winner = publishedId(member, dto.getPublishId());
                if (winner != null) return ResponseEntity.ok(Map.of("result", winner));
            }
            log.error("게시글과 사진을 저장하지 못했습니다", failure);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "result", -500, "message", "게시글을 저장하지 못했습니다. 다시 시도해 주세요."
            ));
        }
        return ResponseEntity.ok(Map.of("result", boardId));
    }

    private Long saveWithPhotos(BoardRequestDto dto, Member member, List<String> urls) {
        dto.setMember(member);
        Board saved = boardService.save(dto);
        List<BoardImg> images = urls.stream()
                .map(url -> BoardImg.builder().board(saved).imgSrc(url).build())
                .toList();
        boardImgService.saveAll(images);
        return saved.getId();
    }

    private boolean isPhoto(MultipartFile file) {
        try (InputStream bytes = file.getInputStream(); var stream = new MemoryCacheImageInputStream(bytes)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            try {
                String extension = StringUtils.getFilenameExtension(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (extension.equals("jpg")) extension = "jpeg";
                if (!format.equals(extension)) return false;
                reader.setInput(stream, true, true);
                return reader.getWidth(0) > 0 && reader.getHeight(0) > 0;
            } finally {
                reader.dispose();
            }
        } catch (IOException invalidPhoto) {
            return false;
        }
    }

    private ResponseEntity<?> photoError(String message) {
        return ResponseEntity.badRequest().body(Map.of("result", -99, "message", message));
    }

    public ResponseEntity<?> validateUpdate(Long id, Member member) {
        Board board = boardService.findById(id);

        if (!board.getMember().getId().equals(member.getId()) && member.getRole() != Role.ADMIN) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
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

        return ResponseEntity.ok(Map.of(
                "result", boardService.updateBoard(dto.getId(), dto.getContent(), dto.getVisibility())
        ));
    }

    @Transactional
    public ResponseEntity<?> deleteBoard(Long boardId, Member member) {
        Board board = boardService.findById(boardId);

        if (!board.getMember().getId().equals(member.getId()) && member.getRole() != Role.ADMIN)
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "result", -1,
                    "message", "본인 게시글만 지울 수 있습니다"
            ));

        favoriteService.deleteByBoard(board);
        replyService.deleteByComments(board.getComment());
        commentService.deleteComment(board);
        imageS3Service.deleteImage(board.getImg());
        boardImgService.deleteBoard(board);
        boardService.deleteById(boardId);

        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "email", member.getEmail()
        ));
    }

    private HashMap<Long, Boolean> checkFavorite(List<Board> boardList, Member member) {
        HashMap<Long, Boolean> map = new HashMap<>();
        boardList.forEach(board -> map.put(board.getId(), false));
        favoriteService.findLikedBoardIds(member, boardList).forEach(boardId -> map.put(boardId, true));

        return map;
    }

    private boolean isOwnerOrFollower(Member viewer, Member author) {
        if (viewer == null || author == null || viewer.getId() == null || author.getId() == null) {
            return false;
        }
        return viewer.getId().equals(author.getId()) || followService.existFollow(viewer, author);
    }

    private ResponseEntity<?> forbiddenVisibility() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "result", -1,
                "message", "비공개 설정으로 조회할 수 없습니다."
        ));
    }

}

package spring.study.board.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.facade.BoardBookmarkApiFacade;
import spring.study.board.facade.BoardApiFacade;
import spring.study.common.component.BusinessResponse;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.ModeratedContent;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Map;

import static spring.study.board.entity.Board.CONTENT_LIMIT;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/board")
public class BoardApiController {
    private final BoardApiFacade boardApiFacade;
    private final JwtManager jwtManager;
    private final ModerationFacade moderationFacade;
    private final BoardBookmarkApiFacade bookmarkFacade;

    @GetMapping("/shared-previews")
    public ResponseEntity<?> sharedPreviews(@RequestParam List<Long> ids) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.sharedPreviews(ids, member);
    }

    @PutMapping("/bookmarks/{boardId}")
    public ResponseEntity<?> bookmark(@PathVariable Long boardId) {
        Member member = jwtManager.requireMember();
        return bookmarkFacade.save(boardId, member);
    }

    @DeleteMapping("/bookmarks/{boardId}")
    public ResponseEntity<?> deleteBookmark(@PathVariable Long boardId) {
        Member member = jwtManager.requireMember();
        return bookmarkFacade.delete(boardId, member);
    }

    @GetMapping("/load")
    public ResponseEntity<?> getBoards(
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit,
            @RequestParam(required = false) String before) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.load(cursor, limit, before, member);
    }

    @GetMapping("/search")
    public ResponseEntity<?> search(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "false") boolean savedOnly,
            @RequestParam(defaultValue = "0") int cursor,
            @RequestParam(defaultValue = "20") int limit) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.search(cursor, limit, query, savedOnly, member);
    }

    @GetMapping("/member/detail")
    public ResponseEntity<?> loadMemberBoards(
            @RequestParam String email,
            @RequestParam(defaultValue = "0", name = "cursor") int cursor,
            @RequestParam(defaultValue = "10", name = "limit") int limit,
            @RequestParam(required = false) String before) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.loadMemberBoards(cursor, limit, before, email, member);
    }

    @GetMapping("/detail")
    public ResponseEntity<?> detail(@RequestParam Long id) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.detail(id, member);
    }

    @PostMapping(value = "/write", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> boardWriteAction(@RequestParam String content,
                                              @RequestParam(required = false) CommonVisibility visibility,
                                              @RequestPart("file") List<MultipartFile> files,
                                              @RequestParam(required = false) String publishId,
                                              @RequestParam(defaultValue = "false") boolean draft,
                                              @RequestParam(required = false) java.time.LocalDateTime publishAt,
                                              @RequestParam(defaultValue = "0") long price,
                                              @RequestParam(required = false) String preview,
                                              @RequestParam(required = false) String payoutAccount,
                                              HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        if (content.length() > CONTENT_LIMIT) throw new IllegalArgumentException("본문은 8,000자까지 입력해 주세요.");
        if (publishId != null) {
            if (!publishId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
                return ApiResponses.badRequest(Map.of("message", "게시 요청 ID가 올바르지 않습니다"));
            }
            Long existing = boardApiFacade.publishedId(member, publishId);
            if (existing != null) return ApiResponses.ok(Map.of("result", existing));
        }

        ResponseEntity<?> rejection = ModeratedContent.BOARD.rejectionFor(
                moderationFacade.validate(content, member, response));
        if (rejection != null) return rejection;

        BoardRequestDto post = BoardRequestDto.builder().content(content).visibility(visibility).build();
        if (price < 0 || price > 1_000_000L || (price == 0 && (preview != null || payoutAccount != null)))
            throw new IllegalArgumentException("유료 게시글 가격은 1원부터 100만 원까지 입력해 주세요.");
        if (price > 0) {
            if (preview == null || preview.isBlank() || preview.strip().length() > 80)
                throw new IllegalArgumentException("구매 전 보여 줄 소개를 80자 이내로 입력해 주세요.");
            if (payoutAccount == null || !payoutAccount.matches("[0-9]{1,32}"))
                throw new IllegalArgumentException("정산받을 본인 입출금 계좌를 선택해 주세요.");
            rejection = ModeratedContent.BOARD.rejectionFor(moderationFacade.validate(preview, member, response));
            if (rejection != null) return rejection;
            post.setPrice(price);
            post.setPreview(preview.strip());
            post.setPayoutAccount(payoutAccount);
        }
        if (publishAt != null && !publishAt.isAfter(spring.study.common.time.ServiceTime.now()))
            return BusinessResponse.INVALID_INPUT.expected(
                    ApiResponses.badRequest(Map.of("message", "예약 시각은 현재보다 늦어야 합니다.")));
        post.setDraft(draft);
        post.setPublishAt(publishAt);
        post.setPublishId(publishId);
        return boardApiFacade.write(post, files, member);
    }

    @PostMapping(value = "/write", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> rejectTextOnlyPost() {
        jwtManager.requireMember();
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of(
                "result", -99,
                "message", "사진이나 동영상을 한 개 이상 첨부해 주세요. 앱을 사용 중이라면 최신 버전에서 다시 시도해 주세요."
        )));
    }

    @PatchMapping("/view")
    public ResponseEntity<?> boardViewAction(@RequestBody BoardRequestDto boardRequestDto, HttpServletResponse response) {
        Member member = jwtManager.requireMember();
        ResponseEntity<?> permission = boardApiFacade.validateUpdate(boardRequestDto.getId(), member);
        if (permission != null) return permission;

        if (boardRequestDto.getContent() != null && boardRequestDto.getContent().length() > CONTENT_LIMIT)
            throw new IllegalArgumentException("본문은 8,000자까지 입력해 주세요.");
        ResponseEntity<?> rejection = ModeratedContent.BOARD.rejectionFor(
                moderationFacade.validate(boardRequestDto.getContent(), member, response));
        if (rejection != null) return rejection;

        return boardApiFacade.update(boardRequestDto, member);
    }

    @DeleteMapping("/view/delete")
    public ResponseEntity<?> boardViewDeleteAction(@RequestParam Long id) {
        Member member = jwtManager.requireMember();
        return boardApiFacade.deleteBoard(id, member);
    }
}

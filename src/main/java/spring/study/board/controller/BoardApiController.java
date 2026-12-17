package spring.study.board.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.facade.BoardFacade;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.facade.CommonFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/board")
@Slf4j
public class BoardApiController {
    private final BoardFacade boardFacade;
    private final JwtManager jwtManager;
    private final CommonFacade commonFacade;
    private final ModerationFacade moderationFacade;
    private final BoardBookmarkFacade bookmarkFacade;

    @GetMapping("/shared-previews")
    public ResponseEntity<?> sharedPreviews(@RequestParam List<Long> ids, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        return member == null ? commonFacade.unauthorized() : boardFacade.sharedPreviews(ids, member);
    }

    @PutMapping("/bookmarks/{boardId}")
    public ResponseEntity<?> bookmark(@PathVariable Long boardId, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        return bookmarkFacade.save(boardId, member);
    }

    @DeleteMapping("/bookmarks/{boardId}")
    public ResponseEntity<?> deleteBookmark(@PathVariable Long boardId, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        return bookmarkFacade.delete(boardId, member);
    }

    @GetMapping("/load")
    public ResponseEntity<?> getBoards(@RequestParam(defaultValue = "0", name = "cursor") int cursor, @RequestParam(defaultValue = "10", name = "limit") int limit, @RequestParam(required = false) String before, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return boardFacade.load(cursor, limit, before, member);
    }

    @GetMapping("/search")
    public ResponseEntity<?> search(@RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "false") boolean savedOnly, @RequestParam(defaultValue = "0") int cursor, @RequestParam(defaultValue = "20") int limit, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        return boardFacade.search(cursor, limit, query, savedOnly, member);
    }

    @GetMapping("/member/detail")
    public ResponseEntity<?> loadMemberBoards(@RequestParam String email, @RequestParam(defaultValue = "0", name = "cursor") int cursor, @RequestParam(defaultValue = "10", name = "limit") int limit, @RequestParam(required = false) String before, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return boardFacade.loadMemberBoards(cursor, limit, before, email, member);
    }

    @GetMapping("/detail")
    public ResponseEntity<?> detail(@RequestParam Long id, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return boardFacade.detail(id, member);
    }

    @PostMapping(value = "/write", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> boardWriteAction(@RequestParam String content,
                                              @RequestParam(required = false) CommonVisibility visibility,
                                              @RequestPart("file") List<MultipartFile> files,
                                              @RequestParam(required = false) String publishId,
                                              @RequestParam(defaultValue = "false") boolean draft,
                                              @RequestParam(required = false) java.time.LocalDateTime publishAt,
                                              HttpServletRequest request, HttpServletResponse response) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (publishId != null) {
            if (!publishId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
                return ResponseEntity.badRequest().body(Map.of("message", "게시 요청 ID가 올바르지 않습니다"));
            }
            Long existing = boardFacade.publishedId(member, publishId);
            if (existing != null) return ResponseEntity.ok(Map.of("result", existing));
        }

        ResponseEntity<?> validation = validateContent(content, member, response);
        if (validation != null) return validation;

        BoardRequestDto post = BoardRequestDto.builder().content(content).visibility(visibility).build();
        if (publishAt != null && !publishAt.isAfter(spring.study.common.time.ServiceTime.now()))
            return spring.study.common.component.BusinessResponse.INVALID_INPUT.expected(
                    ResponseEntity.badRequest().body(Map.of("message", "예약 시각은 현재보다 늦어야 합니다.")));
        post.setDraft(draft);
        post.setPublishAt(publishAt);
        post.setPublishId(publishId);
        return boardFacade.write(post, files, member);
    }

    @PostMapping(value = "/write", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> rejectTextOnlyPost(HttpServletRequest request) {
        if (jwtManager.getLoginMember(request) == null) return commonFacade.unauthorized();
        return ResponseEntity.badRequest().body(Map.of(
                "result", -99,
                "message", "사진을 한 장 이상 첨부해 주세요. 앱을 사용 중이라면 최신 버전에서 다시 시도해 주세요."
        ));
    }

    @PatchMapping("/view")
    public ResponseEntity<?> boardViewAction(@RequestBody BoardRequestDto boardRequestDto, HttpServletRequest request, HttpServletResponse response){
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        ResponseEntity<?> permission = boardFacade.validateUpdate(boardRequestDto.getId(), member);
        if (permission != null) return permission;

        ResponseEntity<?> validation = validateContent(boardRequestDto.getContent(), member, response);
        if (validation != null) return validation;

        return boardFacade.update(boardRequestDto, member);
    }

    @DeleteMapping("/view/delete")
    public ResponseEntity<?> boardViewDeleteAction(@RequestParam() Long id, HttpServletRequest request){
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return boardFacade.deleteBoard(id, member);
    }

    private ResponseEntity<?> validateContent(String content, Member member, HttpServletResponse response) {
        int risk = moderationFacade.validate(content, member, response);
        if (risk == 0) return null;

        if (risk == -99)
            return ResponseEntity.badRequest().body(Map.of("result", -99, "message", "게시글 내용이 없습니다"));

        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("result", -risk, "message", "금칙어를 사용하였습니다"));
    }
}

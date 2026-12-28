package spring.study.memo.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import spring.study.memo.dto.MemoRequestDto;
import spring.study.memo.dto.MemoSettingsRequestDto;
import spring.study.memo.dto.MemoContentRequestDto;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.facade.MemoApiFacade;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/memos")
public class MemoApiController {
    private final MemoApiFacade memoApiFacade;

    @GetMapping("/csrf")
    public ResponseEntity<?> csrf(CsrfToken token) {
        return memoApiFacade.csrf(token);
    }

    @GetMapping({"", "/"})
    public ResponseEntity<?> list(@AuthenticationPrincipal Member member,
                                  @RequestParam(defaultValue = "") String query,
                                  @RequestParam(defaultValue = "false") boolean pinnedOnly,
                                  @RequestParam(required = false) MemoColor color,
                                  @RequestParam(defaultValue = "0") int page) {
        return memoApiFacade.list(member, query, pinnedOnly, color, page);
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<?> history(@PathVariable Long id, @AuthenticationPrincipal Member member) {
        return memoApiFacade.history(id, member);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> find(@PathVariable Long id, @AuthenticationPrincipal Member member) {
        return memoApiFacade.find(id, member);
    }

    @PostMapping({"", "/"})
    public ResponseEntity<?> create(@RequestBody MemoRequestDto request,
                                    @AuthenticationPrincipal Member member,
                                    @RequestParam(defaultValue = "false") boolean draft) {
        return memoApiFacade.create(request, member, draft);
    }

    @PatchMapping("/{id}/draft")
    public ResponseEntity<?> saveDraft(@PathVariable Long id,
                                       @RequestBody MemoContentRequestDto request,
                                       @AuthenticationPrincipal Member member) {
        return memoApiFacade.saveDraft(id, request, member);
    }

    @GetMapping("/{id}/status")
    public ResponseEntity<?> status(@PathVariable Long id, @AuthenticationPrincipal Member member) {
        return memoApiFacade.status(id, member);
    }

    @PostMapping("/{id}/reload")
    public ResponseEntity<?> reload(@PathVariable Long id, @RequestParam Long version, @AuthenticationPrincipal Member member) {
        return memoApiFacade.reload(id, version, member);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody MemoRequestDto request, @AuthenticationPrincipal Member member) {
        return memoApiFacade.update(id, request, member);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id, @RequestParam Long version, @AuthenticationPrincipal Member member) {
        return memoApiFacade.delete(id, version, member);
    }

    @PatchMapping("/{id}/settings")
    public ResponseEntity<?> updateSettings(@PathVariable Long id, @RequestBody MemoSettingsRequestDto request, @AuthenticationPrincipal Member member) {
        return memoApiFacade.updateSettings(id, request, member);
    }
}

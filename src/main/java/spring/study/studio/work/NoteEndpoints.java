package spring.study.studio.work;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoContentRequestDto;
import spring.study.memo.facade.MemoApiFacade;
import spring.study.studio.work.SharedNotes.*;

import java.util.List;

@RestController
@RequestMapping("/api/studio/notes")
@RequiredArgsConstructor
public class NoteEndpoints {
    private final SharedNotes actions;
    private final MemoApiFacade memos;

    @GetMapping
    public List<Note> notes(@AuthenticationPrincipal Member me) {
        return actions.notes(me);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> open(@AuthenticationPrincipal Member me,@PathVariable long id) {
        return memos.openShared(me, id);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> save(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody MemoContentRequestDto data) {
        return memos.saveShared(me, id, data);
    }

    @PutMapping("/{id}/folder")
    public void folder(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody Folder folder) {
        actions.folder(me, id, folder);
    }

    @PostMapping("/{id}/share")
    public void share(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody Share request) {
        actions.share(me, id, request);
    }

    @GetMapping("/{id}/edits")
    public List<Change> history(@AuthenticationPrincipal Member me, @PathVariable long id) {
        return actions.history(me,id);
    }
}

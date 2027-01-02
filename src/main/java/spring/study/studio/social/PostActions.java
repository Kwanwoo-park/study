package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.board.entity.Board;
import spring.study.board.facade.BoardApiFacade;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;
import spring.study.common.time.ServiceTime;
import java.util.List;
import static spring.study.board.entity.Board.CONTENT_LIMIT;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@RestController
@RequestMapping("/api/studio/posts")
@RequiredArgsConstructor
@Slf4j
public class PostActions {
    private final PostShelf shelf;
    private final BoardApiFacade boards;
    private final ModerationPolicy moderation;
    private final TransactionRunner transactions;

    @GetMapping
    public List<PostShelf.Item> list(@AuthenticationPrincipal Member me) { return shelf.list(me); }

    @PostMapping("/{id}/restore")
    public void restore(@AuthenticationPrincipal Member me, @PathVariable long id) { shelf.restore(me,id); }

    @PutMapping("/{id}")
    public void edit(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody PostShelf.Edit edit) {
        require(moderation.validate(text(edit.content(), CONTENT_LIMIT),me)==0,"게시글 내용을 확인해 주세요.");
        shelf.edit(me,id,edit);
    }

    @DeleteMapping("/{id}")
    public void erase(@AuthenticationPrincipal Member me, @PathVariable long id) {
        transactions.write(() -> {
            Board post = found(shelf.lock(id));
            allowed(post.getMember().getId().equals(me.getId()));
            boards.purge(post);
            return true;
        });
    }
}

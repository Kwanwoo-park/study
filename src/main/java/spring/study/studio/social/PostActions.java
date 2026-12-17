package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.board.facade.BoardFacade;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;
import spring.study.common.time.ServiceTime;
import java.util.List;
import static spring.study.studio.Checks.*;

@RestController
@RequestMapping("/api/studio/posts")
@RequiredArgsConstructor
@Slf4j
public class PostActions {
    private final PostShelf shelf;
    private final BoardFacade boards;
    private final ModerationPolicy moderation;
    private final TransactionRunner transactions;

    @GetMapping
    public List<PostShelf.Item> list(@AuthenticationPrincipal Member me) { return shelf.list(me); }

    @PostMapping("/{id}/restore")
    public void restore(@AuthenticationPrincipal Member me, @PathVariable long id) { shelf.restore(me,id); }

    @PutMapping("/{id}")
    public void edit(@AuthenticationPrincipal Member me, @PathVariable long id, @RequestBody PostShelf.Edit edit) {
        require(moderation.validate(text(edit.content(),255),me)==0,"게시글 내용을 확인해 주세요.");
        shelf.edit(me,id,edit);
    }

    @DeleteMapping("/{id}")
    public void erase(@AuthenticationPrincipal Member me, @PathVariable long id) {
        transactions.write(() -> {
            var post = found(shelf.lock(id));
            allowed(post.getMember().getId().equals(me.getId()));
            boards.purge(post);
            return true;
        });
    }

    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void publishDue() {
        for (long id : shelf.due()) {
            try {
                transactions.write(() -> {
                    var post = shelf.lock(id);
                    if (post == null || post.getReleaseAt() == null || post.getReleaseAt().isAfter(ServiceTime.now())) return false;
                    if ("TRASH".equals(post.getPublication())) boards.purge(post);
                    else if (post.getMember().isAccessBlocked()) {
                        post.setPublication("DRAFT");
                        post.setReleaseAt(null);
                    } else shelf.publish(post);
                    return true;
                });
            } catch (RuntimeException error) { log.warn("게시글 예약 작업 실패 id={}",id,error); }
        }
    }
}

package spring.study.studio.social;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.board.entity.Board;
import spring.study.board.facade.BoardApiFacade;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class PostScheduler {
    private final PostShelf shelf;
    private final BoardApiFacade boards;
    private final TransactionRunner transactions;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.StudyCache cache;

    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void publishDue() {
        if (cache == null) processDue();
        else cache.runScheduled("publish",java.time.Duration.ofMinutes(2),this::processDue);
    }

    private void processDue() {
        spring.study.studio.ops.BatchRun.process(shelf.due(),id->process(id,false));
    }

    public void process(long id,boolean manual) {
        transactions.write(() -> {
            Board post = shelf.lock(id);
            if (post==null || post.getReleaseAt()==null || post.getReleaseAt().isAfter(ServiceTime.now())) return false;
            if ("TRASH".equals(post.getPublication()) && !manual) boards.purge(post);
            else if (!"SCHEDULED".equals(post.getPublication())) return false;
            else if (post.getMember().isAccessBlocked()) {
                post.setPublication("DRAFT");
                post.setReleaseAt(null);
            } else shelf.publish(post);
            return true;
        });
    }
}

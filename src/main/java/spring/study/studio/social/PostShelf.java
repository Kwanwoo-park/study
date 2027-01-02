package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import spring.study.common.time.ServiceTime;
import java.util.*;
import static spring.study.board.entity.Board.CONTENT_LIMIT;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Component
@RequiredArgsConstructor
public class PostShelf {
    private final EntityManager em;
    private final org.springframework.context.ApplicationEventPublisher events;

    public record Item(long id, String content, String visibility, List<String> photos, String status, LocalDateTime at,
                       long price, String preview) {}
    public record Edit(String content, CommonVisibility visibility, LocalDateTime at, boolean publish) {}

    @Transactional(readOnly=true)
    public List<Item> list(Member me) {
        List<Board> entries = em.unwrap(org.hibernate.Session.class).createNativeQuery("""
                select * from board where member_id=?1 and publication<>'LIVE'
                and (publication<>'TRASH' or release_at>?2) order by board_id desc
                """, Board.class).setParameter(1,me.getId()).setParameter(2,ServiceTime.now()).getResultList();
        return entries.stream().map(b -> new Item(b.getId(), b.getContent(), b.getVisibility().name(),
                b.getImg().stream().map(image -> image.displayUrl(b)).toList(), b.getPublication(), b.getReleaseAt(),
                b.getPrice(), b.getPreview())).toList();
    }

    Board lock(long id) {
        return (Board) em.unwrap(org.hibernate.Session.class).createNativeQuery("select * from board where board_id=?1 and publication<>'LIVE' for update", Board.class)
                .setParameter(1,id).getResultStream().findFirst().orElse(null);
    }

    @Transactional
    public void restore(Member me, long id) {
        Board post = found(lock(id));
        allowed(post.getMember().getId().equals(me.getId()));
        require(post.getPublication().equals("TRASH") && post.getReleaseAt().isAfter(ServiceTime.now()), "복구 기간이 지났습니다.");
        post.setPublication("LIVE");
        events.publishEvent(spring.study.activity.Activity.of(spring.study.activity.Activity.Kind.EDIT,
                me.getId(), post.getId(), null));
        post.setReleaseAt(null);
    }

    @Transactional
    public void edit(Member me, long id, Edit changes) {
        Board post = found(lock(id));
        allowed(post.getMember().getId().equals(me.getId()) && !"TRASH".equals(post.getPublication()));
        require(!post.getImg().isEmpty(), "사진이나 동영상을 먼저 선택해 주세요.");
        post.changeContent(text(changes.content, CONTENT_LIMIT));
        post.changeVisibility(changes.visibility);
        if (changes.publish) publish(post);
        else {
            require(changes.at == null || changes.at.isAfter(ServiceTime.now()), "미래 시각을 선택해 주세요.");
            post.setPublication(changes.at == null ? "DRAFT" : "SCHEDULED");
            post.setReleaseAt(changes.at);
        }
    }

    @Transactional(readOnly=true)
    public List<Long> due() {
        return em.unwrap(org.hibernate.Session.class).createNativeQuery("""
                select board_id from board where publication in ('SCHEDULED','TRASH') and release_at<=?1
                order by release_at limit 50
                """,Long.class).setParameter(1,ServiceTime.now()).getResultList();
    }

    void publish(Board post) {
        require(!post.getImg().isEmpty() && !post.getContent().isBlank(), "사진이나 동영상을 첨부하고 본문을 입력해 주세요.");
        post.setPublication("LIVE");
        post.setReleaseAt(null);
        post.changeRegisterTime(ServiceTime.now());
        events.publishEvent(Mention.post(post));
    }
}

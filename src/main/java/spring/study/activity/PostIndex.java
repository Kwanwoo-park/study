package spring.study.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

import java.util.*;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
class PostIndex {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]{2,60}");
    private final EntityManager em;

    @Transactional
    public void refresh(long id) {
        Board board = em.find(Board.class, id, jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        em.createQuery("delete from SearchTerm t where t.boardId=:id").setParameter("id", id).executeUpdate();
        if (board == null || !"LIVE".equals(board.getPublication()) || board.isPaid()
                || board.getVisibility() != CommonVisibility.PUBLIC) return;
        TOKEN.matcher(board.getContent().toLowerCase(Locale.ROOT)).results()
                .map(java.util.regex.MatchResult::group).distinct().limit(64)
                .forEach(term -> em.persist(new SearchTerm(id, term)));
    }

    @Transactional(readOnly = true)
    public List<String> suggest(String raw, Member viewer) {
        String prefix = raw.strip().toLowerCase(Locale.ROOT);
        if (!TOKEN.matcher(prefix).matches()) return List.of();
        return em.createQuery("""
                select t.term from SearchTerm t, board b
                where t.boardId=b.id and t.term like :prefix and b.visibility=PUBLIC and b.price=0
                and locate(t.term,lower(b.content))>0
                and not exists (select m.id from MemberMark m where m.owner=:viewer and m.kind=MUTE
                    and m.target=cast(b.member.id as string))
                group by t.term order by count(t) desc,t.term
                """, String.class).setParameter("prefix", prefix + "%").setParameter("viewer", viewer)
                .setMaxResults(8).getResultList();
    }

    @Transactional(readOnly = true)
    public List<Long> page(long after) {
        return em.createQuery("select b.id from board b where b.id>:after order by b.id", Long.class)
                .setParameter("after", after).setMaxResults(100).getResultList();
    }
}

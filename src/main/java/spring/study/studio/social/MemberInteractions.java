package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.dto.Reactions;
import spring.study.member.entity.Member;
import spring.study.studio.Marks;

import java.util.LinkedHashMap;
import java.util.List;

import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.studio.MemberMark.Kind.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberInteractions {
    private final EntityManager em;
    private final Marks marks;

    private record ReactionCount(String label, long count, int mine) {}

    public List<RoomAccess.Person> muted(Member viewer) {
        return em.createQuery("""
                select u.id, u.name from member u, MemberMark m
                where m.owner = :viewer and m.kind = :kind and m.target = cast(u.id as string)
                """, RoomAccess.Person.class).setParameter("viewer", viewer).setParameter("kind", MUTE).getResultList();
    }

    @Transactional
    public void mute(Member viewer, long id, boolean mute) {
        require(id != viewer.getId(), "자기 자신은 숨길 수 없습니다.");
        found(em.find(Member.class, id));
        marks.set(viewer, MUTE, String.valueOf(id), mute ? "mute" : null);
    }

    @Transactional
    public Reactions react(Member viewer, String key, String emoji) {
        Reactions.validate(emoji);
        marks.set(viewer, CHAT_EMOJI, key, emoji.isEmpty() ? null : emoji);
        return summary(viewer, key);
    }

    public Reactions summary(Member viewer, String key) {
        List<ReactionCount> rows = em.createQuery("""
                select m.label, count(m), max(case when m.owner = :viewer then 1 else 0 end)
                from MemberMark m where m.kind = :kind and m.target = :key group by m.label
                """, ReactionCount.class).setParameter("viewer", viewer).setParameter("kind", CHAT_EMOJI)
                .setParameter("key", key).getResultList();
        LinkedHashMap<String, Long> counts = new LinkedHashMap<>();
        String mine = null;
        for (ReactionCount row : rows) {
            counts.put(row.label(), row.count());
            if (row.mine() == 1) mine = row.label();
        }
        return new Reactions(counts, mine);
    }
}

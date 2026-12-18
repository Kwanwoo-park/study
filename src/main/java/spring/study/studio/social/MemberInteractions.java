package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.member.entity.Member;
import spring.study.studio.Marks;
import spring.study.studio.MemberMark.Kind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberInteractions {
    private static final Set<String> EMOJI = Set.of("👍", "❤️", "😂", "😮", "😢", "👏");

    private final EntityManager em;
    private final Marks marks;

    public record Reactions(Map<String, Long> counts, String mine) {}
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
    public Reactions react(Member viewer, Kind kind, String key, String emoji) {
        require(emoji != null && (emoji.isEmpty() || EMOJI.contains(emoji)), "반응을 확인해 주세요.");
        marks.set(viewer, kind, key, emoji.isEmpty() ? null : emoji);
        return summary(viewer, kind, key);
    }

    public Board board(long id) {
        return found(em.find(Board.class, id));
    }

    public Reactions summary(Member viewer, Kind kind, String key) {
        var rows = em.createQuery("""
                select m.label, count(m), max(case when m.owner = :viewer then 1 else 0 end)
                from MemberMark m where m.kind = :kind and m.target = :key group by m.label
                """, ReactionCount.class).setParameter("viewer", viewer).setParameter("kind", kind)
                .setParameter("key", key).getResultList();
        var counts = new LinkedHashMap<String, Long>();
        String mine = null;
        for (var row : rows) {
            counts.put(row.label(), row.count());
            if (row.mine() == 1) mine = row.label();
        }
        return new Reactions(counts, mine);
    }
}

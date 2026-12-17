package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.Board;
import spring.study.common.service.VisibilityAccessPolicy;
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
    private final RoomAccess access;
    private final VisibilityAccessPolicy visibility;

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

    public Reactions reactions(Member viewer, String type, String key) {
        return summary(viewer, target(viewer, type, key), key);
    }

    @Transactional
    public Reactions react(Member viewer, String type, String key, String emoji) {
        var kind = target(viewer, type, key);
        require(emoji != null && (emoji.isEmpty() || EMOJI.contains(emoji)), "반응을 확인해 주세요.");
        marks.set(viewer, kind, key, emoji.isEmpty() ? null : emoji);
        return summary(viewer, kind, key);
    }

    private Kind target(Member viewer, String type, String key) {
        return switch (type) {
            case "board" -> {
                require(key.matches("[1-9][0-9]{0,17}"), "게시글 번호를 확인해 주세요.");
                allowed(visibility.canViewBoard(found(em.find(Board.class, Long.valueOf(key))), viewer));
                yield BOARD_EMOJI;
            }
            case "chat" -> {
                access.messageRoom(viewer, key);
                yield CHAT_EMOJI;
            }
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private Reactions summary(Member viewer, Kind kind, String key) {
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

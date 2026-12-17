package spring.study.studio;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.member.entity.Member;
import spring.study.studio.MemberMark.Kind;
import java.util.List;

@Component
@RequiredArgsConstructor
public class Marks {
    private final EntityManager em;

    public MemberMark get(Member owner, Kind kind, String key) {
        return em.createQuery("from MemberMark where owner=:owner and kind=:kind and target=:key", MemberMark.class)
                .setParameter("owner", owner).setParameter("kind", kind).setParameter("key", key)
                .getResultList().stream().findFirst().orElse(null);
    }

    public List<MemberMark> mine(Member owner, Kind kind) {
        return em.createQuery("from MemberMark where owner=:owner and kind=:kind order by changedAt desc", MemberMark.class)
                .setParameter("owner", owner).setParameter("kind", kind).getResultList();
    }

    public List<MemberMark> forTarget(Kind kind, String key) {
        return em.createQuery("from MemberMark m join fetch m.owner where m.kind=:kind and m.target=:key", MemberMark.class)
                .setParameter("kind", kind).setParameter("key", key).getResultList();
    }

    public void set(Member owner, Kind kind, String key, String value) {
        lock(owner);
        var mark = get(owner, kind, key);
        if (value == null) {
            if (mark != null) em.remove(mark);
            return;
        }
        if (mark == null) {
            mark = new MemberMark(em.getReference(Member.class, owner.getId()), kind, key);
            em.persist(mark);
        }
        mark.change(value);
    }

    public void lock(Member owner) {
        em.find(Member.class, owner.getId(), LockModeType.PESSIMISTIC_WRITE);
    }
}

package spring.study.studio.work;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.dto.HubSection;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static spring.study.member.dto.HubSection.add;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class Discovery {
    private final EntityManager em;

    private record Event(Long id, String room, String label, LocalDateTime at) {}
    private record DiaryTitle(Long id, String title) {}

    public List<Item> diaries(Member viewer, String q) {
        return em.createQuery("""
                select d.id, d.title from diary d where d.member = :viewer
                and (locate(lower(:q), lower(d.title)) > 0 or locate(lower(:q), lower(cast(d.content as string))) > 0)
                order by d.registerTime desc
                """, DiaryTitle.class).setParameter("viewer", viewer).setParameter("q", q).setMaxResults(8).getResultList()
                .stream().map(d -> new Item("DIARY", d.id, d.title, "일기 열기")).toList();
    }

    public List<Item> profiles(String q) {
        return em.createQuery("""
                from member m where m.visibility = :visible and locate(lower(:q), lower(m.name)) > 0 order by m.name, m.id
                """, Member.class).setParameter("visible", CommonVisibility.PUBLIC).setParameter("q", q).setMaxResults(8)
                .getResultList().stream().filter(m -> !m.isAccessBlocked()).map(m -> new Item("MEMBER", m.getId(), m.getName(), "프로필 보기")).toList();
    }

    public List<HubSection> today(Member viewer) {
        ArrayList<HubSection> groups = new ArrayList<>();
        LocalDateTime now = ServiceTime.now();
        add(groups, "다가오는 약속", em.createQuery("""
                select p.id, p.room.roomId, p.title, p.meetingAt from ChatPoll p where p.meetingAt >= :now
                and exists (select c.room.id from ChatRoomMember c where c.room = p.room and c.member = :viewer)
                order by p.meetingAt
                """, Event.class).setParameter("viewer", viewer).setParameter("now", now).setMaxResults(2).getResultList()
                .stream().map(e -> new Item("MEETING", e.room, e.label, e.at.toString().replace('T', ' '), e.id.toString())).toList());
        return groups;
    }
}

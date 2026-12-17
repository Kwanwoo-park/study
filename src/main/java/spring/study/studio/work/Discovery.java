package spring.study.studio.work;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.service.BoardService;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.HubSection;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.entity.Member;
import spring.study.studio.social.RoomAccess;
import spring.study.studio.ops.OpsControls;
import spring.study.studio.video.VideoCatalog;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static spring.study.member.dto.HubSection.add;
import static spring.study.studio.Checks.require;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class Discovery {
    private final EntityManager em;
    private final BoardService boards;
    private final RoomAccess rooms;
    private final VideoCatalog videos;
    private final OpsControls controls;

    private record Event(String room, String label, LocalDateTime at) {}
    private record Due(String room, String label, LocalDate due) {}
    private record DiaryTitle(Long id, String title) {}

    public List<HubSection> load(Member viewer, String query) {
        require(query.length() <= 120, "검색어는 120자까지 입력해 주세요.");
        var groups = new ArrayList<HubSection>();
        var flags = controls.flags();
        String q = query.strip();
        if (!q.isEmpty()) search(groups, viewer, q);
        else if (flags.getOrDefault("groups", true)) today(groups, viewer);
        if (flags.getOrDefault("videos", true)) addVideos(groups, viewer, q);
        return groups;
    }

    private void search(List<HubSection> groups, Member viewer, String q) {
        var posts = boards.searchCards(viewer, q, false, null, 0);
        add(groups, "게시글·댓글", HubSection.boardItems(posts).stream().limit(8).toList());
        add(groups, "참여 중인 대화", rooms.search(viewer, q).stream()
                .map(hit -> new Item("CHAT", hit.room(), hit.text(), "원문 보기", hit.id())).toList());
        add(groups, "내 일기", diaries(viewer, q));
        add(groups, "공개 프로필", profiles(q));
    }

    private List<Item> diaries(Member viewer, String q) {
        return em.createQuery("""
                select d.id, d.title from diary d where d.member = :viewer
                and (locate(lower(:q), lower(d.title)) > 0 or locate(lower(:q), lower(cast(d.content as string))) > 0)
                order by d.registerTime desc
                """, DiaryTitle.class).setParameter("viewer", viewer).setParameter("q", q).setMaxResults(8).getResultList()
                .stream().map(d -> new Item("DIARY", d.id, d.title, "일기 열기")).toList();
    }

    private List<Item> profiles(String q) {
        return em.createQuery("""
                from member m where m.visibility = :visible and locate(lower(:q), lower(m.name)) > 0 order by m.name, m.id
                """, Member.class).setParameter("visible", CommonVisibility.PUBLIC).setParameter("q", q).setMaxResults(8)
                .getResultList().stream().filter(m -> !m.isAccessBlocked()).map(m -> new Item("MEMBER", m.getId(), m.getName(), "프로필 보기")).toList();
    }

    private void addVideos(List<HubSection> groups, Member viewer, String query) {
        boolean resume = query.isEmpty();
        var matches = videos.list(viewer, resume ? "resume" : "latest", query, "", 0, List.of());
        add(groups, resume ? "보던 영상" : "추천 영상", matches.stream().limit(resume ? 4 : 8)
                .map(v -> new Item("VIDEO", v.id(), v.title(), v.elapsed() / 60 + "분 " + v.elapsed() % 60 + "초부터 보기")).toList());
    }

    private void today(List<HubSection> groups, Member viewer) {
        var now = ServiceTime.now();
        add(groups, "다가오는 약속", em.createQuery("""
                select p.room.roomId, p.title, p.meetingAt from ChatPoll p where p.meetingAt >= :now
                and exists (select c.room.id from ChatRoomMember c where c.room = p.room and c.member = :viewer)
                order by p.meetingAt
                """, Event.class).setParameter("viewer", viewer).setParameter("now", now).setMaxResults(5).getResultList()
                .stream().map(e -> new Item("ROOM", e.room, e.label, e.at.toString().replace('T', ' '))).toList());
        add(groups, "내 그룹 할 일", em.createQuery("""
                select t.room.roomId, t.body, t.due from RoomTask t where t.assignee = :viewer and t.done = false
                and exists (select c.room.id from ChatRoomMember c where c.room = t.room and c.member = :viewer)
                order by t.due asc nulls last, t.id desc
                """, Due.class).setParameter("viewer", viewer).setMaxResults(5).getResultList()
                .stream().map(t -> new Item("ROOM", t.room, t.label, t.due == null ? "기한 없음" : t.due.toString())).toList());
    }
}

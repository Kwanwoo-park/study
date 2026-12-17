package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.studio.Marks;

import java.time.LocalDate;
import java.util.List;

import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.ROOM_PIN;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomCollaboration {
    private final EntityManager em;
    private final RoomAccess access;
    private final Marks marks;
    private final NotificationService notifications;

    public record Task(long id, String body, String assignee, LocalDate due, boolean done, boolean editable, boolean removable) {
        static Task of(RoomTask task, Member viewer) {
            return new Task(task.id, task.body, task.assignee.getName(), task.due, task.done, task.canEdit(viewer), task.canRemove(viewer));
        }
    }

    public record Details(String announcement, boolean host, List<RoomAccess.Person> members, List<Task> tasks, List<RoomAccess.Pin> pins) {}

    @Transactional(readOnly = true)
    public List<RoomAccess.Room> rooms(Member viewer) {
        return access.rooms(viewer);
    }

    @Transactional(readOnly = true)
    public List<RoomAccess.Resource> resources(Member viewer, String code, int page) {
        return access.resources(viewer, code, page);
    }

    @Transactional(readOnly = true)
    public Details detail(Member viewer, String code) {
        var room = access.room(viewer, code);
        var tasks = em.createQuery("from RoomTask t join fetch t.assignee where t.room = :room order by t.done, t.id desc", RoomTask.class)
                .setParameter("room", room).getResultList().stream().map(task -> Task.of(task, viewer)).toList();
        return new Details(room.getAnnouncement(), room.canManage(viewer), access.people(room), tasks, access.pins(viewer, room));
    }

    public void notice(Member viewer, String code, String body) {
        var room = access.room(viewer, code);
        allowed(room.canManage(viewer));
        room.setAnnouncement(body == null || body.isBlank() ? null : text(body, 500));
    }

    public void pin(Member viewer, String id, boolean pinned) {
        var room = access.messageRoom(viewer, id);
        em.lock(room, LockModeType.PESSIMISTIC_WRITE);
        var existing = marks.forTarget(ROOM_PIN, id);
        if (pinned) {
            if (existing.isEmpty()) marks.set(viewer, ROOM_PIN, id, room.getRoomId());
            return;
        }
        for (var pin : existing) {
            allowed(room.canManage(viewer) || pin.getOwner().getId().equals(viewer.getId()));
            em.remove(pin);
        }
    }

    public void create(Member owner, String code, String body, long assignee, LocalDate due) {
        var task = new RoomTask();
        task.room = access.room(owner, code);
        task.owner = owner;
        task.assignee = access.assignee(task.room, assignee);
        task.due = due;
        task.body = text(body, 255);
        em.persist(task);
        if (!task.assignee.getId().equals(owner.getId())) {
            notifications.createNotification(task.assignee, owner.getName() + "님이 공동 할 일을 배정했어요.", Group.CHAT, code);
        }
    }

    public void update(Member viewer, long id, boolean done) {
        var task = participantTask(viewer, id);
        allowed(task.canEdit(viewer));
        task.done = done;
    }

    public void remove(Member viewer, long id) {
        var task = participantTask(viewer, id);
        allowed(task.canRemove(viewer));
        em.remove(task);
    }

    private RoomTask participantTask(Member viewer, long id) {
        var task = found(em.find(RoomTask.class, id));
        access.room(viewer, task.room.getRoomId());
        return task;
    }
}

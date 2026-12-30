package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.entity.ChatRoom;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.studio.Marks;
import spring.study.studio.MemberMark;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.ROOM_PIN;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomCollaboration {
    private final EntityManager em;
    private final RoomAccess access;
    private final Marks marks;

    public record Task(long id, String body, String assignee, LocalDate due, boolean done, boolean editable, boolean removable, long assigneeId, String state, Long meetingId, long revision) {
        public static Task of(RoomTask task, Member viewer) {
            return new Task(task.id, task.body, task.assignee.getName(), task.due, task.done, task.canEdit(viewer), task.canRemove(viewer),
                    task.assignee.getId(), task.state(), task.meetingId, task.revision);
        }
    }

    public record Details(String announcement, boolean host, List<RoomAccess.Person> members, List<Task> tasks, List<RoomAccess.Pin> pins, Long hostId, Long deputyId, boolean canDelegate) {}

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
        ChatRoom room = access.room(viewer, code);
        List<Task> tasks = em.createQuery(
                "from RoomTask t join fetch t.assignee where t.room = :room order by t.done, t.id desc", RoomTask.class)
                .setParameter("room", room).getResultList().stream().map(task -> Task.of(task, viewer)).toList();
        return new Details(room.getAnnouncement(), room.canManage(viewer), access.people(room), tasks, access.pins(viewer, room),
                room.getHostId(), room.getDeputyId(), room.groupName()!=null && (viewer.getRole()==spring.study.member.entity.Role.ADMIN || viewer.getId().equals(room.getHostId())));
    }

    public void save(Member me,String message,String folder) {
        if (folder!=null) access.messageRoom(me,message);
        marks.set(me,spring.study.studio.MemberMark.Kind.CHAT_SAVE,message,
                folder==null ? null : folder.isBlank() ? "미분류" : text(folder,40));
    }

    @Transactional(readOnly=true)
    public List<RoomAccess.Saved> saved(Member me,String query,int page) { return access.saved(me,query,page); }

    public void notice(Member viewer, String code, String body) {
        ChatRoom room = access.room(viewer, code);
        allowed(room.canManage(viewer));
        room.setAnnouncement(body == null || body.isBlank() ? null : text(body, 500));
    }

    public void pin(Member viewer, String id, boolean pinned) {
        ChatRoom room = access.messageRoom(viewer, id);
        em.lock(room, LockModeType.PESSIMISTIC_WRITE);
        List<MemberMark> existing = marks.forTarget(ROOM_PIN, id);
        if (pinned) {
            if (existing.isEmpty()) marks.set(viewer, ROOM_PIN, id, room.getRoomId());
            return;
        }
        for (MemberMark pin : existing) {
            allowed(room.canManage(viewer) || pin.getOwner().getId().equals(viewer.getId()));
            em.remove(pin);
        }
    }

    public Optional<ChatRoom> delegate(Member me, String code, String role, Long id) {
        ChatRoom room = access.lock(me, code);
        allowed(room.groupName()!=null && (me.getRole()==spring.study.member.entity.Role.ADMIN || me.getId().equals(room.getHostId())));
        require("HOST".equals(role) || "DEPUTY".equals(role), "역할을 확인해 주세요.");
        if (id != null) access.assignee(room, id);
        Long previous = "HOST".equals(role) ? room.getHostId() : room.getDeputyId();
        if ("HOST".equals(role)) {
            require(id!=null,"새 방장을 선택해 주세요.");
            room.setHostId(id);
            if (id.equals(room.getDeputyId())) room.setDeputyId(null);
        } else {
            require(id==null || !id.equals(room.getHostId()),"방장과 부방장은 다른 회원이어야 합니다.");
            room.setDeputyId(id);
        }
        return Objects.equals(previous, id) ? Optional.empty() : Optional.of(room);
    }

    public record CreatedTask(RoomTask task, Optional<RoomNotice> notice) {}

    public Optional<RoomNotice> create(Member owner, String code, TaskEdit edit) {
        return createTask(owner, code, edit).notice();
    }

    public CreatedTask createTask(Member owner, String code, TaskEdit edit) {
        ChatRoom room = access.lock(owner, code);
        String key = edit.key()==null ? null : edit.key().toString();
        if (key != null) {
            RoomTask saved = em.createQuery("from RoomTask t where t.room=:room and t.requestKey=:key",RoomTask.class)
                    .setParameter("room",room).setParameter("key",key).getSingleResultOrNull();
            if (saved!=null) {
                allowed(saved.owner.getId().equals(owner.getId()));
                return new CreatedTask(saved, Optional.empty());
            }
        }
        if (edit.meetingId()!=null) found(em.createQuery("""
                select p.id from ChatPoll p where p.id=:id and p.room=:room and p.meetingAt is not null
                """,Long.class).setParameter("id",edit.meetingId()).setParameter("room",room).getSingleResultOrNull());
        RoomTask task = new RoomTask();
        task.room = room;
        task.owner = owner;
        task.meetingId = edit.meetingId();
        task.requestKey = key;
        task.assignee = access.assignee(room, edit.assignee());
        task.due = edit.due();
        task.body = text(edit.body(),255);
        em.persist(task);
        return new CreatedTask(task, assignment(task, owner));
    }

    private Optional<RoomNotice> assignment(RoomTask task, Member actor) {
        if (task.assignee.getId().equals(actor.getId())) return Optional.empty();
        return Optional.of(taskNotice(task, actor.getName() + "님이 공동 할 일을 배정했어요."));
    }

    private RoomNotice taskNotice(RoomTask task, String message) {
        return new RoomNotice(List.of(task.assignee), message, Group.TASK, task.room.getRoomId(), task.id.toString());
    }

    public Optional<RoomNotice> edit(Member me, long id, TaskChange edit) {
        RoomTask task = participantTask(me, id);
        allowed(task.canEdit(me));
        if (edit.revision()!=task.revision) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "다른 참여자가 변경했습니다. 다시 열어 주세요.");
        require(edit.state()!=null && java.util.Set.of("OPEN","DOING","DONE").contains(edit.state()),"상태를 선택해 주세요.");
        boolean changed = !task.assignee.getId().equals(edit.assignee());
        if (changed) {
            allowed(task.canRemove(me));
            task.assignee = access.assignee(task.room,edit.assignee());
        }
        if (changed || !java.util.Objects.equals(task.due,edit.due()) || task.done) task.remindedAt=null;
        task.due=edit.due();
        task.body=text(edit.body(),255);
        task.state(edit.state());
        return changed ? assignment(task, me) : Optional.empty();
    }

    public void update(Member viewer, long id, boolean done) {
        RoomTask task = participantTask(viewer, id);
        allowed(task.canEdit(viewer));
        if (!done && task.done) task.remindedAt=null;
        task.state(done?"DONE":"OPEN");
    }

    public Optional<RoomNotice> remind(long id) {
        RoomTask task = em.find(RoomTask.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (task == null || task.done || task.due == null || !task.due.isBefore(ServiceTime.today())
                || task.remindedAt != null) return Optional.empty();
        boolean participating = access.people(task.room).stream().anyMatch(p -> p.id() == task.assignee.getId());
        task.remindedAt = ServiceTime.now();
        return participating ? Optional.of(taskNotice(task, "기한이 지난 그룹 할 일이 있어요.")) : Optional.empty();
    }

    public void remove(Member viewer, long id) {
        RoomTask task = participantTask(viewer, id);
        allowed(task.canRemove(viewer));
        em.remove(task);
    }

    private RoomTask participantTask(Member viewer, long id) {
        RoomTask task = found(em.find(RoomTask.class, id, LockModeType.PESSIMISTIC_WRITE));
        access.room(viewer, task.room.getRoomId());
        return task;
    }
}

package spring.study.studio.project;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.Board;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.memo.entity.Memo;
import spring.study.notification.service.NotificationService;
import spring.study.studio.Marks;
import spring.study.studio.social.*;
import spring.study.todo.entity.Todo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static spring.study.studio.Checks.*;
import static spring.study.studio.project.TemplateLibrary.checkRevision;

@Service
@RequiredArgsConstructor
@Transactional
public class ProjectApiFacade {
    private final EntityManager em;
    private final Marks marks;
    private final TemplateLibrary templates;
    private final RoomAccess rooms;
    private final RoomCollaboration tasks;
    private final NotificationService notifications;
    private final VisibilityAccessPolicy visibility;
    private final ProjectDraftService draftService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ProjectEditors editors;

    @Transactional(readOnly = true)
    public List<String> editing(Member me, long id, ProjectEditors.Session session) {
        WorkProject project = access(me,id,false);
        allowed(project.room != null && !project.archived && session.tab() != null);
        if (editors == null) return List.of();
        Set<Long> ids = editors.update(id,me.getId(),session);
        if (ids.isEmpty()) return List.of();
        return rooms.people(project.room).stream().filter(person -> ids.contains(person.id()))
                .map(RoomAccess.Person::name).toList();
    }

    public record Create(UUID key, String title, String body, String room, Long templateId, UUID shareKey,
                         LocalDate start, Long templateRevision) {
        public Create(UUID key, String title, String body, String room, Long templateId, UUID shareKey, LocalDate start) {
            this(key, title, body, room, templateId, shareKey, start, null);
        }
    }
    public record Note(String title, String body, long revision, UUID draftKey) {
        public Note(String title,String body,long revision) { this(title,body,revision,null); }
    }
    public record Draft(UUID key, String title, String body, long revision, LocalDateTime savedAt) {}
    public record Change(String actor, String text, LocalDateTime time) {}
    public record Archive(boolean archived) {}
    public record CardEdit(String description, long itemRevision) {}
    public record Position(long adjacent) {}
    public record Candidate(long id, String body, LocalDate due) {}
    public record NewCard(String body, LocalDate due, Long assignee) {}
    public record Move(String state, String from, long revision) {
        private String label() {
            return switch (state) {
                case "DOING" -> "진행 중";
                case "DONE" -> "완료";
                default -> "예정";
            };
        }
    }
    public record Attach(String kind, long sourceId) {}
    public record Summary(long id, String title, String room, boolean archived) {}
    public record Card(long id, long taskId, String body, String state, LocalDate due, String assignee,
                       boolean editable, boolean removable, long revision, long itemRevision, String description, long assigneeId) {
        private static Card personal(ProjectItem item, Member me) {
            Todo todo = item.todo;
            return new Card(item.id, todo.getId(), todo.getContent(), item.taskState(), todo.getDueDate(), me.getName(),
                    true, true, item.revision, item.revision, item.description, me.getId());
        }

        private static Card shared(ProjectItem item, Member me, boolean removable) {
            RoomCollaboration.Task task = RoomCollaboration.Task.of(item.roomTask, me);
            return new Card(item.id, task.id(), task.body(), task.state(), task.due(), task.assignee(),
                    task.editable(), removable || task.removable(), task.revision(), item.revision,
                    item.description, task.assigneeId());
        }
    }
    public record Link(long id, String kind, long sourceId, String title, boolean removable) {}
    public record Details(long id, String title, String body, String room, boolean manage, long revision,
                          List<RoomAccess.Person> people, List<Card> cards, List<Link> links, boolean archived) {}

    @Transactional(readOnly = true)
    public List<Summary> list(Member me) {
        return em.createQuery("""
                select p.id, p.title, r.roomId, p.archived from WorkProject p left join p.room r
                where (p.room is null and p.owner=:me) or exists
                (select c.member.id from ChatRoomMember c where c.room=p.room and c.member=:me)
                order by p.id desc
                """, Summary.class).setParameter("me", me).getResultList();
    }

    private WorkProject access(Member me, long id, boolean write) {
        WorkProject p = found(em.find(WorkProject.class, id, write ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE));
        if (p.room == null) allowed(p.managedBy(me));
        else if (write) rooms.lock(me, p.room.getRoomId());
        else rooms.room(me, p.room.getRoomId());
        return p;
    }

    @Transactional(readOnly = true)
    public Details detail(Member me, long id) {
        WorkProject project = access(me, id, false);
        List<RoomAccess.Person> people = project.room != null
                ? rooms.people(project.room) : List.of(new RoomAccess.Person(me.getId(), me.getName()));
        boolean manager = project.managedBy(me);
        List<Card> cards = new ArrayList<>();
        List<Link> links = new ArrayList<>();
        for (ProjectItem item : items(project)) {
            boolean removable = manager || item.author.getId().equals(me.getId());
            if (item.todo != null) {
                cards.add(Card.personal(item, me));
            } else if (item.roomTask != null) {
                cards.add(Card.shared(item, me, removable));
            } else if (item.memo != null && project.room == null && item.memo.getOwner().getId().equals(me.getId())) {
                links.add(new Link(item.id, "MEMO", item.memo.getId(), item.memo.getTitle(), removable));
            } else if (item.board != null && visibility.canViewBoard(item.board, me)) {
                String content = Objects.requireNonNullElse(item.board.getContent(), "");
                String title = content.lines().findFirst().orElse("게시글");
                links.add(new Link(item.id, "BOARD", item.board.getId(), title, removable));
            }
        }
        String roomId = project.room == null ? null : project.room.getRoomId();
        return new Details(project.id, project.title, project.body, roomId, manager, project.revision, people,
                cards, links, project.archived);
    }

    private List<ProjectItem> items(WorkProject project) {
        return em.createQuery("""
                select i from ProjectItem i left join fetch i.todo left join fetch i.roomTask t
                left join fetch t.assignee left join fetch i.memo left join fetch i.board
                where i.project=:p order by case when i.priorityOrder=0 then i.id else i.priorityOrder end,i.id
                """, ProjectItem.class).setParameter("p", project).getResultList();
    }

    public long create(Member me, Create input) {
        require(input.key != null, "요청 번호가 필요해요.");
        marks.lock(me);
        Long previous = em.createQuery("select p.id from WorkProject p where p.owner=:me and p.requestKey=:key", Long.class)
                .setParameter("me", me).setParameter("key", input.key.toString()).getSingleResultOrNull();
        if (previous != null) return access(me, previous, false).id;

        WorkProject p = new WorkProject();
        p.owner = me;
        p.requestKey = input.key.toString();
        List<TemplatePlan.Step> steps = List.of();
        if (input.templateId != null || input.shareKey != null) {
            TemplateLibrary.Document doc = templateForCopy(me, input);
            TemplatePlan plan = TemplatePlan.read(doc.body(), input.start != null ? input.start : ServiceTime.today());
            p.title = doc.title();
            p.body = plan.notes();
            steps = plan.steps();
        } else {
            p.title = text(input.title, 120);
            p.body = notes(input.body);
            if (input.room != null) p.room = rooms.lock(me, input.room);
        }
        em.persist(p);
        for (TemplatePlan.Step step : steps) personalCard(p, me, step.body(), step.due());
        return p.id;
    }

    private TemplateLibrary.Document templateForCopy(Member me, Create input) {
        require(input.room == null && (input.templateId == null || input.shareKey == null), "개인 프로젝트로 복제해 주세요.");
        if (input.templateId != null) {
            TemplateLibrary.Document doc = templates.own(me, input.templateId);
            if (input.templateRevision != null) checkRevision(doc.revision(), input.templateRevision);
            return doc;
        }

        // A purchase keeps its source id even after the seller rotates or revokes the public URL.
        TemplateLibrary.Offer offer = templates.offerForCopy(me, input.shareKey);
        if (offer.sourceId() > 0) {
            em.createQuery("""
                    update PlanTemplate t set t.copies=t.copies+1 where t.id=:id and t.owner<>:me
                    """).setParameter("id", offer.sourceId()).setParameter("me", me).executeUpdate();
        }
        return new TemplateLibrary.Document(offer.title(), offer.body(), offer.revision());
    }

    private String notes(String body) {
        require(body == null || body.length() <= 20_000, "프로젝트 메모는 20,000자까지 입력해 주세요.");
        return Objects.requireNonNullElse(body, "");
    }

    public void update(Member me, long id, Note note) {
        WorkProject p = access(me, id, true);
        checkRevision(p.revision, note.revision);
        if (!p.title.equals(note.title)) {
            allowed(p.managedBy(me));
            p.title = text(note.title, 120);
        }
        p.body = notes(note.body);
        if (note.draftKey != null) draftService.discard(p, me, note.draftKey);
        log(p,me,"프로젝트 메모 수정");
    }

    public void delete(Member me, long id) {
        WorkProject p = access(me, id, true);
        allowed(p.managedBy(me));
        em.remove(p);
    }

    private void personalCard(WorkProject p, Member me, String body, LocalDate due) {
        ProjectItem item = new ProjectItem(p, me);
        item.todo = Todo.builder().member(me).content(text(body, 255)).build();
        item.todo.changeDueDate(due);
        em.persist(item.todo);
        em.persist(item);
    }

    public void add(Member me, long id, NewCard input) {
        WorkProject p = access(me, id, true);
        if (input.due != null) require(input.due.getYear() >= 1000 && input.due.getYear() <= 9999, "마감일을 확인해 주세요.");
        if (p.room == null) {
            require(input.assignee == null || input.assignee.equals(me.getId()), "개인 할 일은 본인만 담당할 수 있어요.");
            personalCard(p, me, input.body, input.due);
        } else {
            TaskEdit edit = new TaskEdit(input.body, Objects.requireNonNullElse(input.assignee, me.getId()), input.due);
            RoomCollaboration.CreatedTask created = tasks.createTask(me, p.room.getRoomId(), edit);
            created.notice().ifPresent(n -> n.deliver(notifications));
            ProjectItem item = new ProjectItem(p, me);
            item.roomTask = created.task();
            em.persist(item);
        }
        log(p,me,"할 일 추가 · " + input.body);
    }

    private ProjectItem item(WorkProject p, long itemId) {
        return found(em.createQuery("""
                select i from ProjectItem i left join fetch i.todo left join fetch i.roomTask
                where i.id=:id and i.project=:p
                """, ProjectItem.class)
                .setParameter("id", itemId).setParameter("p", p).setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getSingleResultOrNull());
    }

    public void move(Member me, long id, long itemId, Move move) {
        require(move.state != null && Set.of("OPEN", "DOING", "DONE").contains(move.state), "진행 상태를 확인해 주세요.");
        WorkProject project = access(me, id, true);
        ProjectItem item = item(project, itemId);
        if (item.todo != null) {
            movePersonalCard(item, move);
        } else {
            RoomCollaboration.Task task = RoomCollaboration.Task.of(found(item.roomTask), me);
            TaskChange change = new TaskChange(task.body(), task.assigneeId(), task.due(), move.state, move.revision);
            tasks.edit(me, task.id(), change).ifPresent(notice -> notice.deliver(notifications));
        }
        log(project, me, "상태 변경 · " + item.taskTitle() + " → " + move.label());
    }

    private void movePersonalCard(ProjectItem item, Move move) {
        em.refresh(item.todo, LockModeType.PESSIMISTIC_WRITE);
        checkRevision(item.revision, move.revision);
        if (!item.taskState().equals(move.from)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "할 일이 변경됐어요. 다시 열어 주세요.");
        }
        item.todo.changeCompleted(move.state.equals("DONE"));
        item.doing = move.state.equals("DOING");
    }

    private static final String PERSONAL = """
            from todo t where t.member=:scope
            and not exists (select i.id from ProjectItem i where i.todo=t)
            """;
    private static final String ROOM = """
            from RoomTask t where t.room=:scope
            and not exists (select i.id from ProjectItem i where i.roomTask=t)
            """;

    @Transactional(readOnly = true)
    public List<Candidate> available(Member me, long id, int page) {
        require(page >= 0 && page < 10_000, "페이지를 확인해 주세요.");
        WorkProject p = access(me, id, false);
        String query = p.room == null
                ? "select t.id,t.content,t.dueDate " + PERSONAL + "order by t.completed,t.id desc"
                : "select t.id,t.body,t.due " + ROOM + "order by t.done,t.id desc";
        return em.createQuery(query, Candidate.class).setParameter("scope", p.room == null ? me : p.room)
                .setFirstResult(page * 30).setMaxResults(30).getResultList();
    }

    private void linkTask(ProjectItem item, long taskId) {
        // Resolve the source from the project's scope, even when ids overlap between the two tables.
        if (item.project.room == null) {
            item.todo = found(em.createQuery(PERSONAL + "and t.id=:id", Todo.class)
                    .setParameter("scope", item.author).setParameter("id", taskId)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull());
        } else {
            item.roomTask = found(em.createQuery(ROOM + "and t.id=:id", RoomTask.class)
                    .setParameter("scope", item.project.room).setParameter("id", taskId)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull());
        }
        em.persist(item);
    }

    public void attach(Member me, long id, Attach input) {
        WorkProject p = access(me, id, true);
        ProjectItem i = new ProjectItem(p, me);
        if ("TASK".equals(input.kind)) {
            linkTask(i, input.sourceId);
            log(p, me, "기존 할 일 연결");
            return;
        }
        if ("MEMO".equals(input.kind)) {
            allowed(p.room == null);
            i.memo = found(em.find(Memo.class, input.sourceId));
            allowed(i.memo.getOwner().getId().equals(me.getId()));
        } else {
            require("BOARD".equals(input.kind), "연결할 자료를 선택해 주세요.");
            i.board = found(em.find(Board.class, input.sourceId));
            allowed(visibility.canViewBoard(i.board, me));
        }
        Long count = em.createQuery("""
                select count(i) from ProjectItem i where i.project=:p and (i.memo=:memo or i.board=:board)
                """, Long.class).setParameter("p", p).setParameter("memo", i.memo).setParameter("board", i.board).getSingleResult();
        if (count == 0) {
            em.persist(i);
            log(p, me, i.memo != null ? "메모 연결" : "게시글 연결");
        }
    }

    public void unlink(Member me, long id, long itemId) {
        WorkProject p = access(me, id, true);
        ProjectItem i = item(p, itemId);
        allowed(p.managedBy(me) || i.author.getId().equals(me.getId())
                || (i.roomTask != null && RoomCollaboration.Task.of(i.roomTask, me).removable()));
        String kind = i.memo != null ? "메모" : i.board != null ? "게시글" : "할 일";
        em.remove(i);
        log(p, me, kind + " 연결 해제");
    }

    private void log(WorkProject p, Member me, String event) {
        ProjectChange row = new ProjectChange();
        row.project = p;
        row.actor = me.getName();
        row.eventText = event;
        row.changedAt = ServiceTime.now();
        em.persist(row);
    }

    @Transactional(readOnly = true)
    public List<Change> history(Member me, long id) {
        WorkProject p = access(me,id,false);
        return em.createQuery("""
                select e.actor,e.eventText,e.changedAt from ProjectChange e where e.project=:p order by e.id desc
                """,Change.class).setParameter("p",p).setMaxResults(50).getResultList();
    }

    public void archive(Member me, long id, Archive input) {
        WorkProject p = access(me,id,true);
        allowed(p.managedBy(me));
        if (p.archived != input.archived) {
            p.archived = input.archived;
            log(p,me,p.archived ? "프로젝트 보관" : "프로젝트 복원");
        }
    }

    public void cardDescription(Member me, long id, long itemId, CardEdit input) {
        WorkProject p = access(me,id,true);
        ProjectItem i = item(p,itemId);
        allowed(i.todo != null || i.roomTask != null && RoomCollaboration.Task.of(i.roomTask,me).editable());
        checkRevision(i.revision, input.itemRevision);
        require(input.description != null && input.description.length() <= 4000, "카드 설명은 4,000자까지 입력해 주세요.");
        i.description = input.description;
        log(p,me,"카드 설명 수정 · " + i.taskTitle());
    }

    public void position(Member me, long id, long itemId, Position input) {
        WorkProject project = access(me, id, true);
        ProjectItem current = item(project, itemId);
        ProjectItem adjacent = item(project, input.adjacent);
        boolean personal = current.todo != null && adjacent.todo != null;
        boolean shared = current.roomTask != null && adjacent.roomTask != null;
        allowed(personal || (shared && project.managedBy(me)));
        require(current.taskState().equals(adjacent.taskState()), "같은 상태의 카드만 순서를 바꿀 수 있어요.");
        current.swapPosition(adjacent);
        log(project, me, "카드 순서 변경");
    }

    @Transactional(readOnly = true)
    public List<Draft> drafts(Member me, long id) {
        return draftService.recent(access(me, id, false), me).stream()
                .map(d -> new Draft(UUID.fromString(d.editKey), d.title, d.body, d.baseRevision, d.modifiedAt))
                .toList();
    }

    public void draft(Member me, long id, Draft input) {
        WorkProject project = access(me, id, true);
        require(input.key != null && input.title != null && input.title.length() <= 120, "초안을 확인해 주세요.");
        draftService.save(project, me, input.key, input.title, notes(input.body), input.revision);
    }

    public void discard(Member me, long id, UUID key) {
        draftService.discard(access(me, id, true), me, key);
    }

    public TemplateLibrary.Document export(Member me, long id) {
        Details project = detail(me,id);
        allowed(project.manage);
        StringBuilder body = new StringBuilder(project.body);
        if (!project.cards.isEmpty()) {
            LocalDate base = project.cards.stream().map(Card::due).filter(Objects::nonNull).min(LocalDate::compareTo).orElse(null);
            for (Card card : project.cards) {
                body.append("\n- [ ] ").append(card.body.replaceAll("\\R"," "));
                if (card.due != null) body.append(" @+").append(java.time.temporal.ChronoUnit.DAYS.between(base,card.due));
            }
        }
        return new TemplateLibrary.Document(project.title,body.toString().strip(),0);
    }
}

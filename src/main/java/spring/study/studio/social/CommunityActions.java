package spring.study.studio.social;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import spring.study.board.entity.Board;
import spring.study.chat.entity.*;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.*;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.studio.*;
import java.time.LocalDate;
import java.util.*;
import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.*;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
@Transactional
public class CommunityActions {
    private final EntityManager em;
    private final Marks marks;
    private final RoomAccess access;
    private final VisibilityAccessPolicy visibility;
    private final NotificationService notifications;
    private static final List<String> EMOJI = List.of("👍","❤️","😂","😮","😢","👏");

    public record Person(long id,String name) {}
    public record Room(String id,String name) {}
    public record TaskEdit(String body, long assignee, LocalDate due) {}
    public record Task(long id,String body,String assignee,LocalDate due,boolean done,boolean editable,boolean removable) {}
    public record Pin(String id,String text) {}
    public record Details(String announcement,boolean host,List<Person> members,List<Task> tasks,List<Pin> pins) {}
    public record Note(String body) {}
    public record Reactions(Map<String,Long> counts,String mine) {}

    @GetMapping("/rooms")
    public List<Room> rooms(@AuthenticationPrincipal Member me) {
        return em.createQuery("select c.room from ChatRoomMember c where c.member=:me order by c.room.lastChatTime desc",ChatRoom.class)
                .setParameter("me",me).getResultList().stream().map(room -> {
                    var name = room.groupName();
                    if (name == null) name = access.people(room).stream().filter(p->!p.getId().equals(me.getId()))
                            .map(Member::getName).findFirst().orElse("대화방");
                    return new Room(room.getRoomId(),name);
                }).toList();
    }

    @GetMapping("/rooms/{code}")
    public Details detail(@AuthenticationPrincipal Member me,@PathVariable String code) {
        var room = access.room(me,code);
        var people = access.people(room).stream().map(m->new Person(m.getId(),m.getName())).toList();
        var tasks = em.createQuery("from RoomTask t join fetch t.assignee where t.room=:room order by t.done,t.id desc",RoomTask.class)
                .setParameter("room",room).getResultList().stream().map(t->{
                    boolean manage = t.owner.getId().equals(me.getId()) || access.host(room,me);
                    return new Task(t.id,t.body,t.assignee.getName(),t.due,t.done,manage||t.assignee.getId().equals(me.getId()),manage);
                }).toList();
        var pins = em.createQuery("""
                select distinct m from message m, MemberMark p where p.kind=:kind and p.target=m.id
                and m.room=:room and m.message <> :censored and m.status=:active
                and not exists (select h.id from ChatMessageHidden h where h.message=m and h.member=:me)
                order by m.registerTime desc
                """,ChatMessage.class).setParameter("room",room).setParameter("me",me).setParameter("kind",ROOM_PIN)
                .setParameter("censored",ChatMessage.CENSORED_MESSAGE)
                .setParameter("active",ChatMessageStatus.ACTIVE).setMaxResults(30).getResultList().stream()
                .map(m->new Pin(m.getId(),m.displayMessage())).toList();
        return new Details(room.getAnnouncement(),access.host(room,me),people,tasks,pins);
    }

    @PutMapping("/rooms/{code}/notice")
    public void notice(@AuthenticationPrincipal Member me,@PathVariable String code,@RequestBody Note edit) {
        var room=access.room(me,code);
        allowed(access.host(room,me));
        room.setAnnouncement(edit.body==null || edit.body.isBlank()?null:text(edit.body,500));
    }

    @PutMapping("/pins/{id}")
    public void pin(@AuthenticationPrincipal Member me,@PathVariable String id,@RequestParam boolean pinned) {
        var message=access.message(me,id);
        var room=message.getRoom();
        em.lock(room,LockModeType.PESSIMISTIC_WRITE);
        var existing=marks.forTarget(ROOM_PIN,id);
        if (pinned && existing.isEmpty()) marks.set(me,ROOM_PIN,id,room.getRoomId());
        if (!pinned) for(var pin:existing) {
            allowed(access.host(room,me)||pin.getOwner().getId().equals(me.getId()));
            em.remove(pin);
        }
    }

    @PostMapping("/rooms/{code}/tasks")
    public void create(@AuthenticationPrincipal Member me,@PathVariable String code,@RequestBody TaskEdit edit) {
        var task=new RoomTask();
        task.room=access.room(me,code);
        task.owner=me;
        task.assignee=found(access.people(task.room).stream().filter(m->m.getId()==edit.assignee).findFirst().orElse(null));
        task.due=edit.due;
        task.body=text(edit.body,255);
        em.persist(task);
        if (!task.assignee.getId().equals(me.getId()))
            notifications.createNotification(task.assignee,me.getName()+"님이 공동 할 일을 배정했어요.",Group.CHAT,code);
    }

    @PutMapping("/tasks/{id}")
    public void update(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestParam boolean done) {
        var task=found(em.find(RoomTask.class,id));
        var room=access.room(me,task.room.getRoomId());
        allowed(task.assignee.getId().equals(me.getId())||task.owner.getId().equals(me.getId())||access.host(room,me));
        task.done=done;
    }

    @DeleteMapping("/tasks/{id}")
    public void remove(@AuthenticationPrincipal Member me,@PathVariable long id) {
        var task=found(em.find(RoomTask.class,id));
        var room=access.room(me,task.room.getRoomId());
        allowed(task.owner.getId().equals(me.getId())||access.host(room,me));
        em.remove(task);
    }

    @GetMapping("/muted")
    public List<Person> muted(@AuthenticationPrincipal Member me) {
        return em.createQuery("""
            select u from member u,MemberMark m where m.owner=:me and m.kind=:kind and m.target=cast(u.id as string)
            """,Member.class).setParameter("me",me).setParameter("kind",MUTE).getResultList().stream()
                .map(m->new Person(m.getId(),m.getName())).toList();
    }

    @PutMapping("/mute/{id}")
    public void mute(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestParam boolean mute) {
        require(id!=me.getId(),"자기 자신은 숨길 수 없습니다.");
        found(em.find(Member.class,id));
        marks.set(me,MUTE,String.valueOf(id),mute?"mute":null);
    }

    @RequestMapping(value="/reactions/{type}/{key}",method={RequestMethod.GET,RequestMethod.PUT})
    public Reactions reactions(@AuthenticationPrincipal Member me,@PathVariable String type,@PathVariable String key,
                               @RequestParam(required=false) String emoji, jakarta.servlet.http.HttpServletRequest request) {
        var kind = switch (type) {
            case "board" -> {
                require(key.matches("[1-9][0-9]{0,17}"),"게시글 번호를 확인해 주세요.");
                allowed(visibility.canViewBoard(found(em.find(Board.class,Long.valueOf(key))),me));
                yield BOARD_EMOJI;
            }
            case "chat" -> { access.message(me,key); yield CHAT_EMOJI; }
            default -> throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        };
        if ("PUT".equals(request.getMethod())) {
            require(emoji!=null && (emoji.isEmpty() || EMOJI.contains(emoji)),"반응을 확인해 주세요.");
            marks.set(me,kind,key,emoji.isEmpty()?null:emoji);
        }
        var counts=new LinkedHashMap<String,Long>();
        String mine=null;
        for(var m:marks.forTarget(kind,key)) {
            counts.merge(m.getLabel(),1L,Long::sum);
            if(m.getOwner().getId().equals(me.getId())) mine=m.getLabel();
        }
        return new Reactions(counts,mine);
    }
}

package spring.study.studio.social;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name="room_task",uniqueConstraints=@UniqueConstraint(name="uk_room_task_request",columnNames={"room_id","request_key"}),
       indexes=@Index(name="idx_room_task_due",columnList="done,due,reminded_at"))
public class RoomTask {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @OnDelete(action=OnDeleteAction.CASCADE)
    ChatRoom room;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @OnDelete(action=OnDeleteAction.CASCADE)
    Member owner;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @OnDelete(action=OnDeleteAction.CASCADE)
    Member assignee;
    LocalDate due;
    String body;
    boolean done;
    private boolean inProgress;
    LocalDateTime completedAt;
    LocalDateTime remindedAt;
    Long meetingId;
    @Column(length=36) String requestKey;
    @Version long revision;

    public String body() { return body; }

    public static boolean validState(String state) {
        return "OPEN".equals(state) || "DOING".equals(state) || "DONE".equals(state);
    }

    public String state() { return done ? "DONE" : inProgress ? "DOING" : "OPEN"; }

    void state(String state) {
        if ("DONE".equals(state) && !done) completedAt = spring.study.common.time.ServiceTime.now();
        done = "DONE".equals(state);
        inProgress = "DOING".equals(state);
        if (!done) completedAt = null;
    }

    public boolean canRemove(Member participant) {
        return owner.getId().equals(participant.getId()) || room.canManage(participant);
    }

    public boolean canEdit(Member participant) {
        return assignee.getId().equals(participant.getId()) || canRemove(participant);
    }
}

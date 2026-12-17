package spring.study.studio.social;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;
import java.time.LocalDate;

@Entity
@Table(name="room_task")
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

    boolean canRemove(Member participant) {
        return owner.getId().equals(participant.getId()) || room.canManage(participant);
    }

    boolean canEdit(Member participant) {
        return assignee.getId().equals(participant.getId()) || canRemove(participant);
    }
}

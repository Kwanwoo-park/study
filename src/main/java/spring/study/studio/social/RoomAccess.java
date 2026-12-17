package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.chat.entity.*;
import spring.study.member.entity.*;
import java.util.List;
import static spring.study.studio.Checks.*;

@Component
@RequiredArgsConstructor
public class RoomAccess {
    private final EntityManager em;
    public ChatRoom room(Member me,String code) {
        var room = em.createQuery("select c.room from ChatRoomMember c where c.room.roomId=:code and c.member=:me",ChatRoom.class)
                .setParameter("code",code).setParameter("me",me).getResultStream().findFirst().orElse(null);
        allowed(room != null);
        return room;
    }

    public boolean host(ChatRoom room, Member viewer) {
        return viewer.getRole()==Role.ADMIN || viewer.getId().equals(room.getHostId());
    }

    public List<Member> people(ChatRoom room) {
        return em.createQuery("select c.member from ChatRoomMember c where c.room=:room order by c.member.name",Member.class)
                .setParameter("room",room).getResultList();
    }

    public ChatMessage message(Member viewer,String id) {
        return found(em.createQuery("""
                select m from message m where m.id=:id and m.status=:active and m.message <> :censored
                and exists(select c.room.id from ChatRoomMember c where c.room=m.room and c.member=:me)
                and not exists(select h.id from ChatMessageHidden h where h.message=m and h.member=:me)
                """,ChatMessage.class).setParameter("id",id).setParameter("censored",ChatMessage.CENSORED_MESSAGE)
                .setParameter("active",ChatMessageStatus.ACTIVE)
                .setParameter("me",viewer).getResultStream().findFirst().orElse(null));
    }
}

package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Objects;

import static spring.study.studio.Checks.allowed;
import static spring.study.studio.Checks.found;
import static spring.study.studio.MemberMark.Kind.ROOM_PIN;

@Component
@RequiredArgsConstructor
public class RoomAccess {
    private final EntityManager em;

    public record Room(String id, String name) {}
    public record Person(long id, String name) {}
    public record Pin(String id, String text) {}

    private record RoomName(ChatRoom room, String peer) {
        Room display() {
            String title = room.groupName();
            return new Room(room.getRoomId(), title != null ? title : Objects.requireNonNullElse(peer, "대화방"));
        }
    }

    public List<Room> rooms(Member viewer) {
        // Keep the first peer in name order, without loading member entities for every direct chat.
        return em.createQuery("""
                select r, (select min(peer.member.name) from ChatRoomMember peer
                           where peer.room = r and peer.member <> :viewer)
                from ChatRoomMember mine join mine.room r
                where mine.member = :viewer order by r.lastChatTime desc, r.id desc
                """, RoomName.class).setParameter("viewer", viewer).getResultList().stream().map(RoomName::display).toList();
    }

    public ChatRoom room(Member viewer, String code) {
        ChatRoom room = em.createQuery(
                "select c.room from ChatRoomMember c where c.room.roomId = :code and c.member = :viewer", ChatRoom.class)
                .setParameter("code", code).setParameter("viewer", viewer).getSingleResultOrNull();
        allowed(room != null);
        return room;
    }

    public ChatRoom lock(Member viewer, String code) {
        ChatRoom room = found(em.createQuery("from room r where r.roomId=:code", ChatRoom.class)
                .setParameter("code",code).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull());
        allowed(em.createQuery("select count(c) from ChatRoomMember c where c.room=:room and c.member=:me", Long.class)
                .setParameter("room",room).setParameter("me",viewer).getSingleResult() == 1);
        return room;
    }

    public List<Person> people(ChatRoom room) {
        return em.createQuery("select c.member.id, c.member.name from ChatRoomMember c where c.room = :room order by c.member.name", Person.class)
                .setParameter("room", room).getResultList();
    }

    public Member assignee(ChatRoom room, long id) {
        return found(em.createQuery("select c.member from ChatRoomMember c where c.room = :room and c.member.id = :id", Member.class)
                .setParameter("room", room).setParameter("id", id).getSingleResultOrNull());
    }

    private static final String VISIBLE_FILTER = """
            where m.status = :active and m.message <> :censored
            and not exists (select h.id from ChatMessageHidden h where h.message = m and h.member = :viewer)
            """;

    private static final String VISIBLE_MESSAGE = "from message m " + VISIBLE_FILTER;

    public ChatRoom messageRoom(Member viewer, String id) {
        return found(visibleMessages(viewer, "select m.room " + VISIBLE_MESSAGE + """
                and m.id = :id
                and exists (select c.room.id from ChatRoomMember c where c.room = m.room and c.member = :viewer)
                """, ChatRoom.class).setParameter("id", id).getSingleResultOrNull());
    }

    private static final String VISIBLE_TEXT = VISIBLE_MESSAGE + """
            and m.type = spring.study.chat.entity.MessageType.TALK and m.sharedBoardId is null
            """;

    public record Resource(String id, String text) {}
    public record Match(String room, String id, String text) {}

    public List<Match> search(Member viewer, String query) {
        return visibleMessages(viewer, "select m.room.roomId, m.id, m.message " + VISIBLE_TEXT + """
                and exists (select c.room.id from ChatRoomMember c where c.room = m.room and c.member = :viewer)
                and locate(lower(:query), lower(m.message)) > 0
                order by m.registerTime desc, m.id desc
                """, Match.class).setParameter("query", query).setMaxResults(8).getResultList();
    }

    public List<Resource> resources(Member viewer, String code, int page) {
        spring.study.studio.Checks.require(page >= 0 && page < 10000, "페이지를 확인해 주세요.");
        ChatRoom room = room(viewer, code);
        return visibleMessages(viewer, "select m.id, m.message " + VISIBLE_TEXT + """
                and m.room = :room and (lower(m.message) like '%https://%' or lower(m.message) like '%http://%'
                    or lower(m.message) like '%www.%')
                order by m.registerTime desc, m.id desc
                """, Resource.class).setParameter("room", room).setFirstResult(page * 30).setMaxResults(30).getResultList();
    }

    public record Saved(String room, String id, String text, String folder) {}

    public List<Saved> saved(Member viewer, String query, int page) {
        spring.study.studio.Checks.require(page>=0 && page<10000 && query.length()<=120,"검색 범위를 확인해 주세요.");
        return visibleMessages(viewer,"select m.room.roomId, m.id, m.message, p.label from message m join MemberMark p on p.target=m.id " + VISIBLE_FILTER + """
                and p.kind=CHAT_SAVE and p.owner=:viewer
                and exists (select c.room.id from ChatRoomMember c where c.room=m.room and c.member=:viewer)
                and (locate(lower(:q),lower(m.message))>0 or locate(lower(:q),lower(p.label))>0 or :q='')
                order by p.changedAt desc,p.id desc
                """,Saved.class).setParameter("q",query.strip()).setFirstResult(page*30).setMaxResults(30).getResultList();
    }

    public List<Pin> pins(Member viewer, ChatRoom room) {
        return visibleMessages(viewer, "select m.id, m.message " + VISIBLE_MESSAGE + """
                and m.room = :room and exists (select p.id from MemberMark p where p.kind = :kind and p.target = m.id)
                order by m.registerTime desc, m.id desc
                """, Pin.class).setParameter("room", room).setParameter("kind", ROOM_PIN).setMaxResults(30).getResultList();
    }

    private <T> TypedQuery<T> visibleMessages(Member viewer, String jpql, Class<T> type) {
        return em.createQuery(jpql, type).setParameter("viewer", viewer)
                .setParameter("active", ChatMessageStatus.ACTIVE).setParameter("censored", ChatMessage.CENSORED_MESSAGE);
    }
}

package spring.study.chat.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {
    @EntityGraph(attributePaths = "member")
    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoom(ChatRoom room);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ChatRoomMember c where c.room = :room order by c.member.id")
    List<ChatRoomMember> lockParticipants(ChatRoom room);

    @EntityGraph(attributePaths = "member")
    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoomOrderByMember_NameAscMember_IdAsc(ChatRoom room);

    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoomAndMemberNot(ChatRoom room, Member member);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from room r where exists (select c.room.id from ChatRoomMember c where c.member=:member and c.room=r) order by r.id")
    List<ChatRoom> lockForWithdrawal(Member member);

    @Query("select c.member from ChatRoomMember c where c.room = :room and c.member <> :leaving order by c.member.id")
    List<Member> remaining(ChatRoom room, Member leaving);

    @org.springframework.data.jpa.repository.Modifying
    @Query("update RoomTask t set t.assignee=:next, t.remindedAt=null, t.revision=t.revision+1 where t.room=:room and t.assignee=:leaving and t.done=false")
    void handOff(ChatRoom room, Member leaving, Member next);

    @org.springframework.data.jpa.repository.Modifying
    @Query("update RoomTask t set t.owner=:next, t.revision=t.revision+1 where t.room=:room and t.owner=:leaving and t.done=false")
    void preserveTasks(ChatRoom room, Member leaving, Member next);

    interface DirectoryRoom {
        ChatRoom getRoom();
        String getTitleAlias();
    }

    @Query("""
            select r as room, mine.titleAlias as titleAlias from ChatRoomMember mine join mine.room r
            where mine.member = :viewer
            order by r.lastChatTime desc nulls last, r.id
            """)
    List<DirectoryRoom> roomsOf(@Param("viewer") Member viewer);

    interface DirectoryPeer {
        Long getRoomKey();
        Member getParticipant();
    }

    @Query("""
            select peer.room.id as roomKey, participant as participant
            from ChatRoomMember peer join peer.member participant
            where peer.member <> :viewer
              and peer.room in (select mine.room from ChatRoomMember mine where mine.member = :viewer)
            order by peer.room.id, peer.joinedAt nulls first, peer.member.id
            """)
    List<DirectoryPeer> otherParticipants(@Param("viewer") Member viewer);

    @org.springframework.data.jpa.repository.Modifying
    @Query("""
        update ChatRoomMember c set c.lastReadAt = :time, c.lastReadId = :id
        where c.room = :room and c.member = :member
          and (c.lastReadAt is null or c.lastReadAt < :time
               or (c.lastReadAt = :time and (c.lastReadId is null or c.lastReadId < :id)))
        """)
    int advance(@Param("room") ChatRoom room, @Param("member") Member member,
                @Param("time") java.time.LocalDateTime time, @Param("id") String id);

    interface RoomUnread {
        Long getRoomKey();
        long getUnread();
    }

    String COUNTS = "select r.id as roomKey, count(m) as unread ";
    String UNREAD = """
            from ChatRoomMember mine join mine.room r join r.messages m
            where mine.member = :viewer and m.member <> :viewer
              and (mine.lastReadAt is null or m.registerTime > mine.lastReadAt
                   or (m.registerTime = mine.lastReadAt and m.id > mine.lastReadId))
              and (m.status is null or m.status = :active)
              and not exists (
                  select h.id from ChatMessageHidden h where h.message = m and h.member = :viewer
              )
            """;

    @Query(COUNTS + UNREAD + " group by r.id")
    List<RoomUnread> unreadByRoom(@Param("viewer") Member viewer, @Param("active") ChatMessageStatus active);

    @Query("select count(m) " + UNREAD)
    long unreadCount(@Param("viewer") Member viewer, @Param("active") ChatMessageStatus active);

    String REPLIES = UNREAD + """
              and exists (select original.id from message original
                  where original.id = m.replyToId and original.room = r and original.member = :viewer
                    and (original.status is null or original.status = :active)
                    and not exists (select h.id from ChatMessageHidden h
                                    where h.message = original and h.member = :viewer))
            """;

    interface ReplyRoom extends RoomUnread {
        String getMessageId();
    }

    @Query("select hit.roomKey as roomKey, hit.unread as unread, hit.messageId as messageId from ("
            + "select r.id as roomKey, m.id as messageId, count(*) over(partition by r.id) as unread, "
            + "max(m.registerTime) over(partition by r.id) as latest, "
            + "row_number() over(partition by r.id order by m.registerTime, m.id) as positionInRoom "
            + REPLIES + ") hit where hit.positionInRoom = 1 order by hit.latest desc, hit.roomKey")
    List<ReplyRoom> repliesByRoom(Member viewer, ChatMessageStatus active, Pageable page);

    @Query("select distinct r from room r left join fetch r.chatRoomMembers c left join fetch c.member where r.id in :ids")
    List<ChatRoom> withParticipants(List<Long> ids);

    @Transactional(readOnly = true)
    ChatRoomMember findByMemberAndRoom(Member member, ChatRoom room);

    @Transactional(readOnly = true)
    boolean existsByMemberAndRoom(Member member, ChatRoom room);

    @Query("select membership.member from ChatRoomMember membership join membership.room room where room.roomId = :roomId and membership.member.email = :email")
    Optional<Member> findSubscriber(@Param("email") String email, @Param("roomId") String roomId);

    @Transactional
    void deleteByMemberAndRoom(Member member, ChatRoom room);

    @Transactional
    void deleteByMember(Member member);
}

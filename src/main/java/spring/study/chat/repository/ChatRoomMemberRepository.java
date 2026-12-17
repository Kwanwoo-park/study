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
    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoom(ChatRoom room);

    @EntityGraph(attributePaths = "member")
    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoomOrderByMember_NameAscMember_IdAsc(ChatRoom room);

    @Transactional(readOnly = true)
    List<ChatRoomMember> findByRoomAndMemberNot(ChatRoom room, Member member);

    @Transactional(readOnly = true)
    List<ChatRoomMember> findByMember(Member member);

    @Query("""
            select r from ChatRoomMember mine join mine.room r
            where mine.member = :viewer
            order by r.lastChatTime desc nulls last, r.id
            """)
    List<ChatRoom> roomsOf(@Param("viewer") Member viewer);

    @Query("""
            select peer from ChatRoomMember peer
            join fetch peer.member
            join fetch peer.room
            where peer.member <> :viewer
              and peer.room in (select mine.room from ChatRoomMember mine where mine.member = :viewer)
            order by peer.room.id, peer.member.id
            """)
    List<ChatRoomMember> otherParticipants(@Param("viewer") Member viewer);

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

    String REPLIES = UNREAD + """
              and exists (select original.id from message original
                  where original.id = m.replyToId and original.room = r and original.member = :viewer
                    and (original.status is null or original.status = :active)
                    and not exists (select h.id from ChatMessageHidden h
                                    where h.message = original and h.member = :viewer))
            """;

    @Query("select m.id " + REPLIES + " and r = :room order by m.registerTime, m.id")
    List<String> replyTargets(@Param("viewer") Member viewer, @Param("room") ChatRoom room,
                              @Param("active") ChatMessageStatus active, Pageable page);

    @Query(COUNTS + REPLIES + " group by r.id order by max(m.registerTime) desc, r.id")
    List<RoomUnread> repliesByRoom(@Param("viewer") Member viewer, @Param("active") ChatMessageStatus active,
                                   Pageable page);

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

package spring.study.chat.repository;

import org.springframework.data.jpa.repository.EntityGraph;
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

    interface RoomUnread {
        Long getRoomKey();
        long getUnread();
    }

    @Query("""
            select r.id as roomKey, count(m) as unread
            from ChatRoomMember mine join mine.room r join r.messages m
            where mine.member = :viewer and m.member <> :viewer
              and (mine.lastReadAt is null or m.registerTime > mine.lastReadAt)
              and (m.status is null or m.status = :active)
              and not exists (
                  select h.id from ChatMessageHidden h where h.message = m and h.member = :viewer
              )
            group by r.id
            """)
    List<RoomUnread> unreadByRoom(@Param("viewer") Member viewer, @Param("active") ChatMessageStatus active);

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

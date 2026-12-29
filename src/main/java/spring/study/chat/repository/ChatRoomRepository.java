package spring.study.chat.repository;

import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.entity.ChatRoom;

import java.util.Collection;
import java.util.List;

@Repository
public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {
    @Query("""
            select new spring.study.chat.dto.AdminChatRoom(r.roomId, r.name, r.count, r.directRoom)
            from room r order by r.id desc
            """)
    List<AdminChatRoom> adminRooms();

    @Query("""
            select new spring.study.chat.dto.AdminChatRoom(r.roomId, r.name, r.count, r.directRoom)
            from room r
            where :term = '' or locate(lower(:term), lower(r.name)) > 0 or r.roomId = :term
            order by r.id desc
            """)
    Slice<AdminChatRoom> adminRooms(@Param("term") String term, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    ChatRoom findForUpdateByRoomId(String roomId);

    @Transactional(readOnly = true)
    ChatRoom findByRoomId(String roomId);

    @Query("select r.roomId from room r where r.directPair = :pair")
    String directCode(String pair);

    @Query("""
            select r.roomId from ChatRoomMember mine join mine.room r
            where mine.member.id = :first and r.directPair is null
              and (r.directRoom = true or r.directRoom is null) and r.name in :names
              and exists (select c.room.id from ChatRoomMember c where c.room = r and c.member.id = :second)
              and 2 = (select count(c.member.id) from ChatRoomMember c where c.room = r)
            order by r.lastChatTime desc, r.id desc
            """)
    List<String> legacyDirectCodes(long first, long second, Collection<String> names, Pageable page);

    @Transactional(readOnly = true)
    List<ChatRoom> findByRoomIdIn(Collection<String> roomIds);

    @Transactional
    void deleteByRoomId(String roomId);
}

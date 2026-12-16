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
            select new spring.study.chat.dto.AdminChatRoom(r.roomId, r.name, r.count)
            from room r order by r.id desc
            """)
    List<AdminChatRoom> adminRooms();

    @Query("""
            select new spring.study.chat.dto.AdminChatRoom(r.roomId, r.name, r.count)
            from room r
            where :term = '' or locate(lower(:term), lower(r.name)) > 0 or r.roomId = :term
            order by r.id desc
            """)
    Slice<AdminChatRoom> adminRooms(@Param("term") String term, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    ChatRoom findForUpdateByRoomId(String roomId);

    @Transactional(readOnly = true)
    ChatRoom findByRoomId(String roomId);

    @Transactional(readOnly = true)
    ChatRoom findByName(String name);

    @Transactional(readOnly = true)
    List<ChatRoom> findByRoomIdIn(Collection<String> roomIds);

    @Transactional
    void deleteByRoomId(String roomId);
}

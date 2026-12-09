package spring.study.chat.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.member.entity.Member;
import spring.study.chat.dto.ChatSearchResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, String> {
    @Query("""
            select new spring.study.chat.dto.ChatSearchResult(m.id, m.message, m.registerTime)
            from message m
            where m.room = :room and m.type = spring.study.chat.entity.MessageType.TALK
              and (m.status is null or m.status = spring.study.chat.entity.ChatMessageStatus.ACTIVE)
              and m.message <> :censored
              and (:start is null or m.registerTime >= :start)
              and (:end is null or m.registerTime <= :end)
              and not exists (select h.id from ChatMessageHidden h where h.message = m and h.member = :member)
              and (lower(m.message) like :#{#pattern.original()} escape '!'
                or lower(m.message) like :#{#pattern.english()} escape '!'
                or lower(m.message) like :#{#pattern.korean()} escape '!')
            order by m.registerTime desc, m.id desc
            """)
    List<ChatSearchResult> searchVisible(@Param("room") ChatRoom room, @Param("member") Member member,
            @Param("pattern") spring.study.common.search.KeyboardSearch.LikePatterns pattern,
            @Param("censored") String censored, @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end, Pageable pageable);

    @Query("""
            select m from message m
            where m.room = :room and m.id = :id
              and m.status = spring.study.chat.entity.ChatMessageStatus.ACTIVE
              and not exists (select h.id from ChatMessageHidden h where h.message = m and h.member = :member)
            """)
    @Transactional(readOnly = true)
    Optional<ChatMessage> findVisibleReference(@Param("room") ChatRoom room, @Param("member") Member member, @Param("id") String id);

    @Query("""
            select m
            from message m
            where m.room = :room
              and not exists (
                  select h.id
                  from ChatMessageHidden h
                  where h.message = m and h.member = :member
              )
            """)
    @Transactional(readOnly = true)
    List<ChatMessage> findVisibleByRoom(@Param("room") ChatRoom room,
                                        @Param("member") Member member,
                                        Pageable pageable);

    @Query("""
            select m from message m
            where m.room = :room
              and (m.registerTime > :time or (m.registerTime = :time and m.id > :id))
              and not exists (
                  select h.id from ChatMessageHidden h
                  where h.message = m and h.member = :member
              )
            order by m.registerTime, m.id
            """)
    @Transactional(readOnly = true)
    List<ChatMessage> findVisibleAfter(@Param("room") ChatRoom room,
                                       @Param("member") Member member,
                                       @Param("time") LocalDateTime time,
                                       @Param("id") String id,
                                       Pageable pageable);

    @Query("""
            select count(m)
            from message m
            where m.room = :room
              and m.member <> :member
              and (m.status is null or m.status = :activeStatus)
              and not exists (
                  select h.id
                  from ChatMessageHidden h
                  where h.message = m and h.member = :member
              )
            """)
    @Transactional(readOnly = true)
    long countVisibleUnread(@Param("room") ChatRoom room,
                            @Param("member") Member member,
                            @Param("activeStatus") ChatMessageStatus activeStatus);

    @Query("""
            select count(m)
            from message m
            where m.room = :room
              and m.member <> :member
              and m.registerTime > :registerTime
              and (m.status is null or m.status = :activeStatus)
              and not exists (
                  select h.id
                  from ChatMessageHidden h
                  where h.message = m and h.member = :member
              )
            """)
    @Transactional(readOnly = true)
    long countVisibleUnreadAfter(@Param("room") ChatRoom room,
                                 @Param("member") Member member,
                                 @Param("registerTime") LocalDateTime registerTime,
                                 @Param("activeStatus") ChatMessageStatus activeStatus);

    @Transactional(readOnly = true)
    List<ChatMessage> findByRoom(ChatRoom room);

    @Transactional(readOnly = true)
    List<ChatMessage> findByRoom(ChatRoom room, Pageable pageable);

    @Transactional(readOnly = true)
    Optional<ChatMessage> findFirstByRoomAndStatusOrderByRegisterTimeDesc(ChatRoom room, ChatMessageStatus status);

    @Transactional(readOnly = true)
    List<ChatMessage> findByRegisterTimeBetween(LocalDateTime start, LocalDateTime end);

    @Transactional
    void deleteByRoom(ChatRoom room);

    @Transactional
    void deleteByMember(Member member);
}

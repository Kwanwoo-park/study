package spring.study.chat.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.dto.ActiveRoom;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatSearchResult;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, String> {
    // History keeps deletion placeholders. Only references and search require active messages.
    String VISIBLE = """
            where m.room = :room
              and not exists (select h.id from ChatMessageHidden h where h.message = m and h.member = :member)
            """;
    String VISIBLE_IN_ROOM = "from message m " + VISIBLE;
    String AFTER = """
              and (m.registerTime > :time or (m.registerTime = :time and m.id > :id))
            """;
    String HISTORY = """
            select new spring.study.chat.dto.ChatMessageResponseDto(
                m.id, m.replyToId, m.sharedBoardId, m.message, m.type,
                new spring.study.chat.dto.ChatMemberSummary(
                    sender.id, sender.email, sender.name, sender.role, sender.profile, sender.visibility),
                m.registerTime, m.updateTime, m.status, m.edited, m.editedByAdmin, m.deletedByAdmin)
            from message m left join m.member sender
            """ + VISIBLE;

    @Query("select distinct h.message.room.id from ChatMessageHidden h where h.member=:me and h.message.registerTime=h.message.room.lastChatTime")
    java.util.Set<Long> hiddenPreviews(@Param("me") Member me);

    String VISIBLE_TEXT = "select new spring.study.chat.dto.ChatSearchResult(m.id, m.message, m.registerTime) " + VISIBLE_IN_ROOM + """
              and m.type = spring.study.chat.entity.MessageType.TALK
              and (m.status is null or m.status = spring.study.chat.entity.ChatMessageStatus.ACTIVE)
              and m.message <> :censored
            """;

    @Query(VISIBLE_TEXT + "and m.sharedBoardId is null and m.id in :ids")
    List<ChatSearchResult> findLinkSources(@Param("room") ChatRoom room, @Param("member") Member member,
                                           @Param("ids") List<String> ids, @Param("censored") String censored);

    @Query(VISIBLE_TEXT + """
              and (:start is null or m.registerTime >= :start)
              and (:end is null or m.registerTime <= :end)
              and (lower(m.message) like :#{#pattern.original()} escape '!'
                or lower(m.message) like :#{#pattern.english()} escape '!'
                or lower(m.message) like :#{#pattern.korean()} escape '!')
            order by m.registerTime desc, m.id desc
            """)
    Slice<ChatSearchResult> searchVisible(@Param("room") ChatRoom room, @Param("member") Member member,
            @Param("pattern") spring.study.common.search.KeyboardSearch.LikePatterns pattern,
            @Param("censored") String censored, @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end, Pageable pageable);

    String REFERENCE = VISIBLE_IN_ROOM + """
              and m.status = spring.study.chat.entity.ChatMessageStatus.ACTIVE
              and m.type in (spring.study.chat.entity.MessageType.TALK, spring.study.chat.entity.MessageType.IMAGE)
            """;

    @Query("select m " + REFERENCE + "and m.id = :id")
    @EntityGraph(attributePaths = {"member", "room"})
    @Transactional(readOnly = true)
    Optional<ChatMessage> findVisibleReference(@Param("room") ChatRoom room, @Param("member") Member member, @Param("id") String id);

    @Query("select m.id " + REFERENCE + "and m.id in :ids")
    Set<String> visibleReferenceIds(@Param("room") ChatRoom room, @Param("member") Member member,
                                    @Param("ids") List<String> ids);

    @Query(HISTORY + "order by m.registerTime desc, m.id desc")
    @Transactional(readOnly = true)
    List<ChatMessageResponseDto> findVisibleByRoom(@Param("room") ChatRoom room,
                                        @Param("member") Member member,
                                        Pageable pageable);

    @Query("select exists (select m.id " + VISIBLE_IN_ROOM + AFTER + ")")
    @Transactional(readOnly = true)
    boolean existsVisibleAfter(@Param("room") ChatRoom room, @Param("member") Member member,
                               @Param("time") LocalDateTime time, @Param("id") String id);

    @Query(HISTORY + AFTER + "order by m.registerTime, m.id")
    @Transactional(readOnly = true)
    Slice<ChatMessageResponseDto> findVisibleAfter(@Param("room") ChatRoom room,
                                        @Param("member") Member member,
                                        @Param("time") LocalDateTime time,
                                        @Param("id") String id,
                                        Pageable pageable);

    @Query(HISTORY + """
              and (m.registerTime < :time or (m.registerTime = :time and m.id < :id))
            order by m.registerTime desc, m.id desc
            """)
    @Transactional(readOnly = true)
    List<ChatMessageResponseDto> findVisibleBefore(@Param("room") ChatRoom room,
                                       @Param("member") Member member,
                                       @Param("time") LocalDateTime time,
                                       @Param("id") String id,
                                       Pageable pageable);

    @Transactional(readOnly = true)
    List<ChatMessage> findByRoom(ChatRoom room);

    @Transactional(readOnly = true)
    List<ChatMessage> findByRoom(ChatRoom room, Pageable pageable);

    @Transactional(readOnly = true)
    Optional<ChatMessage> findFirstByRoomAndStatusOrderByRegisterTimeDesc(ChatRoom room, ChatMessageStatus status);

    @Transactional(readOnly = true)
    @Query(value = """
            select new spring.study.admin.dto.ActiveRoom(r.id, r.roomId, r.lastMessage)
            from message m join m.room r where m.registerTime between :start and :end
            group by r.id, r.roomId, r.lastMessage order by max(m.registerTime) desc, r.id desc
            """, countQuery = "select count(distinct m.room.id) from message m where m.registerTime between :start and :end")
    Page<ActiveRoom> activeRooms(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, Pageable pageable);

    @Transactional
    void deleteByRoom(ChatRoom room);

    @Transactional
    void deleteByMember(Member member);
}

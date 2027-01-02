package spring.study.notification.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Status;
import spring.study.notification.dto.NotificationGroupCount;
import spring.study.notification.dto.NotificationItem;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {
    String INBOX_FILTER = """
            from Notification n
            where n.member = :member and (:group is null or n.notiGroup = :group)
            """;
    String INBOX_ITEMS = """
            select new spring.study.notification.dto.NotificationItem(
                n.id, n.message, n.readStatus, n.notiGroup, n.url,
                n.registerTime, n.updateTime, n.commentId, n.replyId, n.targetId)
            """ + INBOX_FILTER;

    @Transactional(readOnly = true)
    @Query(value = INBOX_ITEMS + "order by n.updateTime desc, n.id desc",
            countQuery = "select count(n) " + INBOX_FILTER)
    Page<NotificationItem> findInbox(@Param("member") Member member, @Param("group") Group group, Pageable pageable);

    // Page by the original section, but keep projecting the current readStatus for display.
    String UNREAD_AT = "(n.readStatus = spring.study.notification.entity.Status.UNREAD or (n.readAt is not null and n.readAt > :asOf))";
    String HISTORY_ORDER = """
             and n.updateTime <= :asOf
             and (:beforeTime is null or n.updateTime < :beforeTime or (n.updateTime = :beforeTime and n.id < :beforeId))
             order by n.updateTime desc, n.id desc
            """;

    @Query(INBOX_ITEMS + " and " + UNREAD_AT + HISTORY_ORDER)
    List<NotificationItem> findUnreadHistory(Member member, Group group, LocalDateTime asOf, LocalDateTime beforeTime, Long beforeId, Pageable pageable);

    @Query(INBOX_ITEMS + " and not " + UNREAD_AT + " and (:since is null or n.updateTime >= :since)" + HISTORY_ORDER)
    List<NotificationItem> findReadHistory(Member member, Group group, LocalDateTime asOf, LocalDateTime since, LocalDateTime beforeTime, Long beforeId, Pageable pageable);

    @Query("select case when " + UNREAD_AT + " then true else false end " + INBOX_FILTER + "and n.id = :id and n.updateTime = :revision")
    Optional<Boolean> wasUnread(Member member, Group group, LocalDateTime asOf, Long id, LocalDateTime revision);

    @Query("select n.id " + INBOX_FILTER + "and n.updateTime <= :asOf and " + UNREAD_AT)
    List<Long> unreadIdsAt(Member member, Group group, LocalDateTime asOf, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("""
            select new spring.study.notification.dto.NotificationGroupCount(n.notiGroup, count(n), max(n.updateTime))
            from Notification n where n.member = :member and n.readStatus = :status
            group by n.notiGroup
            """)
    List<NotificationGroupCount> countUnreadByGroup(@Param("member") Member member, @Param("status") Status status);

    // Reading must not update the event timestamp or move old notifications into today's history.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.readStatus = :status, n.readAt = :readAt where n.id = :id and n.readStatus <> :status")
    int updateReadStatus(@Param("id") Long id, @Param("status") Status status, @Param("readAt") LocalDateTime readAt);

    @Modifying(clearAutomatically = true)
    @Query("""
            update Notification n set n.readStatus = :status, n.readAt = :readBefore
            where n.member.id = :id and n.readStatus <> :status
            and n.updateTime <= :readBefore
            """)
    int updateAll(@Param("id") Long id, @Param("status") Status status, @Param("readBefore") LocalDateTime readBefore);

    @Modifying(clearAutomatically = true)
    @Query("""
            update Notification n set n.readStatus = spring.study.notification.entity.Status.READ, n.readAt = :readAt
            where n.member = :member and n.notiGroup = :group and n.url = :url
            and n.readStatus = spring.study.notification.entity.Status.UNREAD
            and n.updateTime <= :readBefore
            """)
    int markGroupRead(Member member, Group group, String url, LocalDateTime readBefore, LocalDateTime readAt);

    @Transactional(readOnly = true)
    List<Notification> findByMember(Member member);

    @Transactional(readOnly = true)
    List<Notification> findByMemberAndReadStatus(Member member, Status readStatus);

    @Transactional(readOnly = true)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Notification> findFirstByMemberAndNotiGroupAndUrlAndReadStatusOrderByIdDesc(Member member, Group notiGroup, String url, Status readStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Notification> findForReadById(Long id);

    @Transactional(readOnly = true)
    long countByMemberAndReadStatus(Member member, Status readStatus);

    @Transactional(readOnly = true)
    long countByMember(Member member);

    @Transactional
    void deleteByMember(Member member);
}

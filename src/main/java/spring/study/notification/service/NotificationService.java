package spring.study.notification.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.common.component.PageQueries;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Status;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationDispatch;
import spring.study.notification.dto.NotificationGroupCount;
import spring.study.notification.dto.NotificationItem;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.dto.NotificationHistoryResponse;
import spring.study.common.exception.ResourceNotFoundException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class NotificationService {
    private static final String UNREAD_KEY = "unread:";
    private static final String GROUPS_KEY = "groups:";
    private static final int COUNT_TTL_SECONDS = 20;

    private final NotificationRepository notificationRepository;
    private final ApplicationEventPublisher events;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.StudyCache cache;

    private record Groups(List<NotificationGroupCount> rows) {}

    @TransactionalEventListener(fallbackExecution = true)
    public void onDispatch(NotificationDispatch event) { invalidate(event.memberId()); }

    @TransactionalEventListener(fallbackExecution = true)
    public void onRead(NotificationReadState event) { invalidate(event.memberId()); }

    private void invalidate(long id) {
        if (cache == null) return;
        cache.invalidate(UNREAD_KEY + id);
        cache.invalidate(GROUPS_KEY + id);
    }

    private boolean cacheable() {
        return cache != null && TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }

    @Transactional
    public Notification createNotification(Member member, String message, Group group) {
        return createNotification(member, message, group, null);
    }

    @Transactional
    public Notification createNotification(Member member, String message, Group group, String url) {
        return createNotification(member, message, group, url, null, null);
    }

    @Transactional
    public Notification createNotification(Member member, String message, Group group, String url, Long commentId, Long replyId) {
        Notification unread = findGroupNotification(member, group, url).orElse(null);
        return saveAndSend(member, message, group, url, unread, commentId, replyId);
    }

    @Transactional
    public Notification createUngrouped(Member member, String message, Group group, String url) {
        return saveAndSend(member, message, group, url, null, null, null);
    }

    @Transactional
    public void notifyDiscussion(Member recipient, Member writer, Long boardId, Long commentId, Long replyId) {
        if (writer.getId().equals(recipient.getId())) return;

        Group group = replyId == null ? Group.COMMENT : Group.REPLY;
        String message = writer.getName() + (group == Group.COMMENT
                ? "님이 게시물에 댓글을 작성하였습니다"
                : "님이 회원님의 댓글에 답글을 작성하였습니다");
        createNotification(recipient, message, group, boardId.toString(), commentId, replyId).addMember(recipient);
    }

    @Transactional
    public void notifyChat(List<ChatRoomMember> list, Member member, String messageId) {
        for (ChatRoomMember roomMember : list) {
            createNotification(roomMember.getMember(), member.getName() + "님이 메시지를 보냈습니다.", Group.CHAT, roomMember.getRoom().getRoomId())
                    .setTargetId(messageId);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Notification lockUnread(Member owner, long id, Group group) {
        Notification alert = notificationRepository.findForReadById(id)
                .filter(item -> item.getMember().getId().equals(owner.getId()))
                .orElseThrow(this::missingAlert);
        if (alert.getReadStatus() != Status.UNREAD)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 확인한 알림입니다.");
        if (alert.getNotiGroup() != group) throw missingAlert();
        return alert;
    }

    private ResponseStatusException missingAlert() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "내 항목을 찾을 수 없습니다.");
    }

    @Transactional
    public void updateRead(Notification notification) {
        updateRead(notification.getId());
    }

    @Transactional
    public int updateAllRead(Member member, LocalDateTime readBefore) {
        int updated = notificationRepository.updateAll(member.getId(), Status.READ, readBefore);

        events.publishEvent(new NotificationReadState(member.getId(), null, null, null, readBefore));

        return updated;
    }

    @Transactional
    public void markGroupUrlRead(Member member, Group group, String url) {
        markGroupUrlRead(member, group, url, LocalDateTime.now());
    }

    @Transactional
    public void markGroupUrlRead(Member member, Group group, String url, LocalDateTime readBefore) {
        if (url == null || url.isBlank()) {
            return;
        }

        notificationRepository.updateReadStatusByMemberAndGroupAndUrl(member, group, url, Status.UNREAD, Status.READ, readBefore);
        events.publishEvent(new NotificationReadState(member.getId(), null, group.name(), url, readBefore));
    }

    @Transactional
    public void closeRealtime(Member member, Group group, String url) {
        findGroupNotification(member, group, url).ifPresent(notification -> {
            markAsRead(notification);
            requestDispatch(notification);
        });
    }

    @Transactional
    public void updateRead(Long id) {
        Notification notification = notificationRepository.findForReadById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 알림입니다"
        ));

        markAsRead(notification);
    }

    @Transactional
    public boolean markReadIfOwner(Long id, Member member) {
        Notification notification = requireForRead(id);
        if (notification.getMember() == null || !notification.getMember().getId().equals(member.getId())) return false;
        markAsRead(notification);
        return true;
    }

    private Notification requireForRead(Long id) {
        return notificationRepository.findForReadById(id)
                .orElseThrow(() -> new ResourceNotFoundException("알림을 찾을 수 없습니다"));
    }

    private void markAsRead(Notification notification) {
        coordinateRead(notification);
        notificationRepository.updateReadStatus(notification.getId(), Status.READ);
        notification.changeToRead();
    }

    private void coordinateRead(Notification notification) {
        // Capture scalars inside the transaction; never retain a lazy entity in the callback.
        LocalDateTime readBefore = LocalDateTime.now();
        LocalDateTime revision = notification.getUpdateTime() == null ? notification.getRegisterTime() : notification.getUpdateTime();

        if (revision != null && revision.isAfter(readBefore))
            readBefore = revision;

        events.publishEvent(new NotificationReadState(notification.getMember().getId(), notification.getId(), null, null, readBefore));
    }

    @Transactional(readOnly = true)
    public NotificationHistoryResponse findHistory(Member member, Group group, NotificationPeriod period,
                                                   LocalDateTime asOf, LocalDateTime beforeTime, Long beforeId) {
        if ((beforeTime == null) != (beforeId == null))
            throw new IllegalArgumentException("알림 조회 커서를 확인해주세요");

        if (asOf == null)
            asOf = LocalDateTime.now();

        Slice<NotificationItem> page = notificationRepository.findHistory(member, group, period.since(asOf), asOf,
                beforeTime, beforeId, PageRequest.of(0, 30));
        List<NotificationRealtimeEvent> list = page.stream().map(item -> item.toEvent(member.getId())).toList();

        // Clients can extend the period from the last row even when this period is exhausted.
        if (!list.isEmpty()) {
            NotificationRealtimeEvent last = list.get(list.size() - 1);
            beforeTime = last.updateTime();
            beforeId = last.id();
        }

        return new NotificationHistoryResponse(10L, list, page.hasNext(), asOf, beforeTime, beforeId,
                unreadGroups(member));
    }

    private List<NotificationGroupCount> unreadGroups(Member member) {
        if (!cacheable()) return notificationRepository.countUnreadByGroup(member, Status.UNREAD);

        return cache.read(GROUPS_KEY + member.getId(), COUNT_TTL_SECONDS, Groups.class,
                () -> new Groups(notificationRepository.countUnreadByGroup(member, Status.UNREAD))).rows();
    }

    @Transactional
    public void delete(Long id, Member member) {
        Notification notification = requireForRead(id);

        if (!notification.getMember().getId().equals(member.getId()))
            throw new AccessDeniedException("본인의 알림만 삭제할 수 있습니다");

        coordinateRead(notification);
        notificationRepository.delete(notification);
    }

    @Transactional(readOnly = true)
    public Long countUnread(Member member) {
        if (!cacheable()) return notificationRepository.countByMemberAndReadStatus(member, Status.UNREAD);

        return cache.read(UNREAD_KEY + member.getId(), COUNT_TTL_SECONDS, Long.class,
                () -> notificationRepository.countByMemberAndReadStatus(member, Status.UNREAD));
    }

    @Transactional(readOnly = true)
    public Notification findById(Long id) {
        return notificationRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("알림을 찾을 수 없습니다"));
    }

    @Transactional(readOnly = true)
    public Notification findForDelivery(Long id) {
        return notificationRepository.findById(id).orElse(null);
    }

    @Transactional(readOnly = true)
    public Page<NotificationItem> findInbox(Member member, Group group, int page, int size) {
        int limit = PageQueries.boundedSize(size, 100);
        int index = Math.max(page, 0);
        if (!PageQueries.validOffset(index, limit))
            throw new IllegalArgumentException("알림 조회 커서를 확인해주세요");
        return notificationRepository.findInbox(member, group, PageRequest.of(index, limit));
    }

    @Transactional(readOnly = true)
    public List<Notification> findUnread(Member member) {
        return notificationRepository.findByMemberAndReadStatus(member, Status.UNREAD);
    }

    public void deleteByMember(Member member) {
        notificationRepository.deleteByMember(member);
    }

    private Notification saveAndSend(Member member, String message, Group group, String url, Notification notification,
                                     Long commentId, Long replyId) {
        if (notification == null) {
            notification = notificationRepository.save(Notification.builder()
                    .member(member)
                    .message(message)
                    .readStatus(Status.UNREAD)
                    .notiGroup(group)
                    .url(url)
                    .build());
        } else {
            notification.updateUnread(message, url);
        }

        notification.setCommentId(commentId);
        notification.setReplyId(replyId);
        requestDispatch(notification);
        return notification;
    }

    private void requestDispatch(Notification notification) {
        events.publishEvent(new NotificationDispatch(notification.getId(), notification.getMember().getId()));
    }

    private Optional<Notification> findGroupNotification(Member member, Group group, String url) {
        if (url == null || url.isBlank()) return Optional.empty();

        return notificationRepository.findFirstByMemberAndNotiGroupAndUrlAndReadStatusOrderByIdDesc(
                member, group, url, Status.UNREAD);
    }
}

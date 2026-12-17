package spring.study.organizer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.BoardBookmark;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatSendFacade;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.memo.entity.TrashedMemo;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Status;
import spring.study.notification.service.NotificationService;
import spring.study.report.entity.BugProgress;
import spring.study.report.entity.BugReport;
import spring.study.todo.entity.Todo;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class PersonalOrganizer {
    private final EntityManager em;
    private final NotificationService notifications;
    private final ChatSendFacade chat;

    public record Quiet(String start, String end) {}
    public record Report(String title, String state, String build, LocalDateTime updated) {}
    public record Trash(long id, String title, String excerpt, LocalDateTime expires) {}
    public record Pending(String id, String roomId, String body, LocalDateTime at, boolean failed) {}
    public record Bookmark(long id, String author, String text, String folder) {}
    public record Summary(Quiet quiet, List<Report> reports, List<Trash> trash, List<Pending> pending, LocalDate today) {}
    public record Action(String action, String text, String key) {}

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "내 항목을 찾을 수 없습니다.");
    }

    @Transactional(readOnly = true)
    public Summary summary(Member me) {
        var owner = em.find(Member.class, me.getId());
        var reports = em.createQuery("select b from BugReport b where b.reporter=:owner order by b.id desc", BugReport.class)
                .setParameter("owner", owner).setMaxResults(100).getResultList().stream().map(b -> {
            var history = b.getHistory();
            if (history.isEmpty()) return new Report(b.getTitle(), "접수", "", b.getRegisterTime());
            var step = history.get(history.size() - 1);
            return new Report(b.getTitle(), step.getState().getLabel(),
                    step.getState() == BugProgress.State.FIXED ? step.getBuildId() : "", step.getChangedAt());
        }).toList();
        var trash = em.createQuery("""
                select t.id,t.title,substring(t.content,1,100),t.expiresAt from TrashedMemo t
                where t.owner=:owner and t.expiresAt>:now order by t.expiresAt desc
                """, Trash.class).setParameter("owner", owner).setParameter("now", ServiceTime.now()).getResultList();
        var pending = em.createQuery("select s from ScheduledChat s where s.owner=:owner order by s.sendAt", ScheduledChat.class)
                .setParameter("owner", owner).getResultList().stream()
                .map(s -> new Pending(s.getId(), s.getRoom(), s.getBody(), s.getSendAt(), s.isFailed())).toList();
        return new Summary(new Quiet(owner.getQuietStart(), owner.getQuietEnd()), reports, trash, pending, ServiceTime.today());
    }

    @Transactional(readOnly = true)
    public List<Bookmark> bookmarks(Member me) {
        return em.createQuery("""
                select b.id,b.member.name,substring(b.content,1,150),bm.folder
                from BoardBookmark bm join bm.board b where bm.member=:me and
                (b.visibility=:visible or b.member=:me or exists
                 (select f.id from follow f where f.follower=:me and f.following=b.member))
                order by bm.id desc
                """, Bookmark.class).setParameter("me", me).setParameter("visible", CommonVisibility.PUBLIC).getResultList();
    }

    public void folder(Member me, long boardId, String folder) {
        var item = em.createQuery("select b from BoardBookmark b where b.member=:me and b.board.id=:id", BoardBookmark.class)
                .setParameter("me", me).setParameter("id", boardId).getSingleResultOrNull();
        if (item == null) throw missing();
        item.moveTo(Objects.requireNonNullElse(folder, ""));
    }

    public void trash(Member me, long id, boolean restore) {
        var item = em.find(TrashedMemo.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null || !item.getOwner().getId().equals(me.getId()) || !item.getExpiresAt().isAfter(ServiceTime.now()))
            throw missing();
        if (restore) em.persist(item.restore());
        em.remove(item);
    }

    public void quiet(Member me, Quiet hours) {
        var owner = em.find(Member.class, me.getId());
        if (hours.start() == null && hours.end() == null) {
            owner.quietHours(null, null);
            return;
        }
        if (!validTime(hours.start()) || !validTime(hours.end()) || hours.start().equals(hours.end()))
            throw new IllegalArgumentException("시작과 종료는 서로 다른 시각으로 지정해주세요.");
        owner.quietHours(hours.start(), hours.end());
    }

    private static boolean validTime(String value) {
        return value != null && value.matches("([01][0-9]|2[0-3]):[0-5][0-9]");
    }

    public void cancel(Member me, String id) {
        var item = em.find(ScheduledChat.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null || !item.getOwner().getId().equals(me.getId())) throw missing();
        em.remove(item);
    }

    public void respond(Member owner, long id, Action request) {
        var alert = em.find(Notification.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (alert == null || !alert.getMember().getId().equals(owner.getId())) throw missing();
        if (alert.getReadStatus() != Status.UNREAD)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 확인한 알림입니다.");
        if (alert.getNotiGroup() == Group.CHAT && "REPLY".equals(request.action())) {
            if (request.key() == null || !request.key().matches("[a-f0-9-]{36}"))
                throw new IllegalArgumentException("전송 식별자를 확인해 주세요.");
            var result = chat.messageSend(ChatMessageRequestDto.builder().id(request.key())
                    .type(MessageType.TALK).message(request.text()).email(owner.getEmail()).roomId(alert.getUrl()).build());
            if (!result.getStatusCode().is2xxSuccessful()) throw new ResponseStatusException(result.getStatusCode(), "답장할 수 없습니다.");
        } else if (alert.getNotiGroup() == Group.ADMIN && "/todo".equals(alert.getUrl()) && alert.getTargetId() != null) {
            var todo = em.find(Todo.class, Long.valueOf(alert.getTargetId()), LockModeType.PESSIMISTIC_WRITE);
            if (todo == null || !todo.getMember().getId().equals(owner.getId())) throw missing();
            if (!todo.isCompleted()) {
                switch (Objects.requireNonNullElse(request.action(), "")) {
                    case "DONE" -> todo.changeCompleted(true);
                    case "HOUR" -> todo.remindAt(ServiceTime.now().plusHours(1));
                    case "TOMORROW" -> todo.changeDueDate(ServiceTime.today().plusDays(1));
                    default -> throw new IllegalArgumentException("지원하지 않는 동작입니다.");
                }
            }
        } else throw missing();
        notifications.updateRead(alert);
    }
}

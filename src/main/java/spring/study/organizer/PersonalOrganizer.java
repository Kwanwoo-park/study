package spring.study.organizer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.BoardBookmark;
import spring.study.board.entity.BoardImg;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.memo.entity.TrashedMemo;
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

    public record Quiet(String start, String end) {}
    public record Report(String title, String state, String build, LocalDateTime updated) {}
    public record Trash(long id, String title, String excerpt, LocalDateTime expires) {}
    public record Pending(String id, String roomId, String body, LocalDateTime at, boolean failed) {}
    public record Bookmark(long id, String author, String text, String folder, String thumbnailUrl) {
        public Bookmark(long id, String author, String text, String folder, Long imageId, String source) {
            this(id, author, text, folder, BoardImg.previewUrl(id, imageId, source));
        }
    }
    public record Summary(Quiet quiet, List<Report> reports, List<Trash> trash, List<Pending> pending, LocalDate today) {}
    public record Action(String action, String text, String key) {}

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "내 항목을 찾을 수 없습니다.");
    }

    @Transactional(readOnly = true)
    public Summary summary(Member me) {
        Member owner = em.find(Member.class, me.getId());
        List<Report> reports = em.createQuery("select b from BugReport b where b.reporter=:owner order by b.id desc",
                BugReport.class)
                .setParameter("owner", owner).setMaxResults(100).getResultList().stream().map(b -> {
            List<BugProgress> history = b.getHistory();
            if (history.isEmpty()) return new Report(b.getTitle(), "접수", "", b.getRegisterTime());
            BugProgress step = history.get(history.size() - 1);
            return new Report(b.getTitle(), step.getState().getLabel(),
                    step.getState() == BugProgress.State.FIXED ? step.getBuildId() : "", step.getChangedAt());
        }).toList();
        List<Trash> trash = em.createQuery("""
                select t.id,t.title,substring(t.content,1,100),t.expiresAt from TrashedMemo t
                where t.owner=:owner and t.expiresAt>:now order by t.expiresAt desc
                """, Trash.class).setParameter("owner", owner).setParameter("now", ServiceTime.now()).getResultList();
        List<Pending> pending = em.createQuery(
                "select s from ScheduledChat s where s.owner=:owner order by s.sendAt", ScheduledChat.class)
                .setParameter("owner", owner).getResultList().stream()
                .map(s -> new Pending(s.getId(), s.getRoom(), s.getBody(), s.getSendAt(), s.isFailed())).toList();
        return new Summary(new Quiet(owner.getQuietStart(), owner.getQuietEnd()), reports, trash, pending, ServiceTime.today());
    }

    @Transactional(readOnly = true)
    public List<Bookmark> bookmarks(Member me) {
        return em.createQuery("""
                select b.id,b.member.name,
                    case when b.price > 0 then concat('[유료] ', b.preview) else substring(b.content,1,150) end, bm.folder, photo.id, photo.imgSrc
                from BoardBookmark bm join bm.board b
                left join b.img photo on b.price = 0 and photo.id = (select min(i.id) from BoardImg i where i.board = b)
                where bm.member=:me and
                (b.visibility=:visible or b.member=:me or exists
                 (select f.id from follow f where f.follower=:me and f.following=b.member))
                order by bm.id desc
                """, Bookmark.class).setParameter("me", me).setParameter("visible", CommonVisibility.PUBLIC).getResultList();
    }

    public void folder(Member me, long boardId, String folder) {
        BoardBookmark item = em.createQuery("select b from BoardBookmark b where b.member=:me and b.board.id=:id",
                BoardBookmark.class)
                .setParameter("me", me).setParameter("id", boardId).getSingleResultOrNull();
        if (item == null) throw missing();
        item.moveTo(Objects.requireNonNullElse(folder, ""));
    }

    public void trash(Member me, long id, boolean restore) {
        TrashedMemo item = em.find(TrashedMemo.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null || !item.getOwner().getId().equals(me.getId()) || !item.getExpiresAt().isAfter(ServiceTime.now()))
            throw missing();
        if (restore) em.persist(item.restore());
        em.remove(item);
    }

    public void quiet(Member me, Quiet hours) {
        Member owner = em.find(Member.class, me.getId());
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
        ScheduledChat item = em.find(ScheduledChat.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (item == null || !item.getOwner().getId().equals(me.getId())) throw missing();
        em.remove(item);
    }

    public void applyReminder(Member owner, long todoId, String action) {
        Todo todo = em.find(Todo.class, todoId, LockModeType.PESSIMISTIC_WRITE);
        if (todo == null || !todo.getMember().getId().equals(owner.getId())) throw missing();
        if (todo.isCompleted()) return;
        switch (Objects.requireNonNullElse(action, "")) {
            case "DONE" -> todo.changeCompleted(true);
            case "HOUR" -> todo.remindAt(ServiceTime.now().plusHours(1));
            case "TOMORROW" -> todo.changeDueDate(ServiceTime.today().plusDays(1));
            default -> throw new IllegalArgumentException("지원하지 않는 동작입니다.");
        }
    }
}

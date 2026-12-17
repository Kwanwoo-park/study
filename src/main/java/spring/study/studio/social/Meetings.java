package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.entity.ChatPoll;
import spring.study.chat.entity.ChatRoom;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static spring.study.studio.Checks.*;

@Service
@RequiredArgsConstructor
@Transactional
public class Meetings {
    private final EntityManager em;
    private final RoomAccess access;
    private final NotificationService notifications;

    public record Reply(long poll, String name, String answer, boolean mine) {}
    public record Card(long id, String title, LocalDateTime at, boolean manager, long revision, String notes, List<Reply> replies) {}

    @Transactional(readOnly = true)
    public List<Card> list(Member viewer, String code, int page) {
        require(page >= 0 && page < 10000, "페이지를 확인해 주세요.");
        var room = access.room(viewer, code);
        var polls = em.createQuery("""
                from ChatPoll p where p.room = :room and p.meetingAt is not null
                order by case when p.meetingAt >= :now then 0 else 1 end,
                case when p.meetingAt >= :now then p.meetingAt end asc, p.meetingAt desc, p.id desc
                """, ChatPoll.class).setParameter("room", room).setParameter("now", ServiceTime.now())
                .setFirstResult(page * 10).setMaxResults(10).getResultList();
        if (polls.isEmpty()) return List.of();
        var replies = em.createQuery("""
                select a.poll.id, a.member.name, a.answer, case when a.member = :me then true else false end
                from MeetingAttendance a where a.poll in :polls
                and exists (select c.room.id from ChatRoomMember c where c.room = :room and c.member = a.member)
                order by a.id
                """, Reply.class).setParameter("polls", polls).setParameter("room", room).setParameter("me", viewer)
                .getResultList().stream().collect(Collectors.groupingBy(Reply::poll));
        return polls.stream().map(p -> new Card(p.getId(), p.getTitle() + " · " + p.getOptions().get(p.getChosenOption()),
                p.getMeetingAt(), manager(viewer, p), p.getMeetingRevision(), p.getMeetingNotes(),
                replies.getOrDefault(p.getId(), List.of()))).toList();
    }

    private ChatPoll lock(Member viewer, String code, long id) {
        var room = access.room(viewer, code);
        return found(em.createQuery("from ChatPoll p where p.room = :room and p.id = :id and p.meetingAt is not null", ChatPoll.class)
                .setParameter("room", room).setParameter("id", id).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull());
    }

    private boolean manager(Member viewer, ChatPoll poll) {
        return poll.getRoom().canManage(viewer) || viewer.getId().equals(poll.getCreatorId());
    }

    public void reply(Member viewer, String code, long id, String answer) {
        require(Set.of("YES", "NO", "MAYBE").contains(answer), "참석 여부를 선택해 주세요.");
        var poll = lock(viewer, code, id);
        var row = em.createQuery("from MeetingAttendance a where a.poll = :poll and a.member = :me", MeetingAttendance.class)
                .setParameter("poll", poll).setParameter("me", viewer).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull();
        if (row == null) {
            row = new MeetingAttendance();
            row.member = viewer;
            row.poll = poll;
            row.answer = answer;
            em.persist(row);
        } else row.answer = answer;
    }

    public void edit(Member viewer, String code, long id, Long revision, String notes, LocalDateTime at) {
        var poll = lock(viewer, code, id);
        if (!Objects.equals(revision, poll.getMeetingRevision()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 참여자가 수정했습니다. 작성한 내용을 복사한 뒤 새로고침해 주세요.");
        require(notes != null && notes.length() <= 8000, "회의록은 8,000자까지 입력할 수 있습니다.");
        if (at != null && !at.equals(poll.getMeetingAt())) {
            allowed(manager(viewer, poll));
            var now = ServiceTime.now();
            at = at.withSecond(0).withNano(0);
            require(at.isAfter(now) && at.isBefore(now.plusYears(5)), "5년 이내의 미래 시각을 선택해 주세요.");
            if (!at.equals(poll.getMeetingAt())) announce(poll, "약속 변경", at, false);
        }
        poll.editMeeting(notes, at == null ? poll.getMeetingAt() : at);
    }

    public void remind(long id) {
        var poll = em.find(ChatPoll.class, id, LockModeType.PESSIMISTIC_WRITE);
        var now = ServiceTime.now();
        if (poll == null || poll.getMeetingRemindedAt() != null || poll.getMeetingAt() == null
                || !poll.getMeetingAt().isAfter(now) || poll.getMeetingAt().isAfter(now.plusMinutes(30))) return;
        announce(poll, "곧 시작하는 약속", poll.getMeetingAt(), true);
        poll.reminded(now);
    }

    private void announce(ChatPoll poll, String prefix, LocalDateTime at, boolean skipDeclined) {
        ChatRoom room = poll.getRoom();
        var recipients = em.createQuery("""
                select c.member from ChatRoomMember c where c.room = :room and (:skip = false or not exists
                (select a.id from MeetingAttendance a where a.poll = :poll and a.member = c.member and a.answer = 'NO'))
                """, Member.class).setParameter("room", room).setParameter("skip", skipDeclined).setParameter("poll", poll).getResultList();
        for (var member : recipients) {
            notifications.createUngrouped(member, prefix + " · " + poll.getTitle() + " · " + at.toString().replace('T', ' '), Group.CHAT, room.getRoomId());
        }
    }
}

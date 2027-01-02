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

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
@Transactional
public class Meetings {
    private final EntityManager em;
    private final RoomAccess access;

    public record Reply(long poll, String name, String answer, boolean mine) {}
    public record Card(long id, String title, LocalDateTime at, boolean manager, long revision, String notes, List<Reply> replies, boolean repeatable) {}

    @Transactional(readOnly = true)
    public List<Card> list(Member viewer, String code, int page) {
        require(page >= 0 && page < 10000, "페이지를 확인해 주세요.");
        ChatRoom room = access.room(viewer, code);
        List<ChatPoll> polls = em.createQuery("""
                from ChatPoll p where p.room = :room and p.meetingAt is not null
                order by case when p.meetingAt >= :now then 0 else 1 end,
                case when p.meetingAt >= :now then p.meetingAt end asc, p.meetingAt desc, p.id desc
                """, ChatPoll.class).setParameter("room", room).setParameter("now", ServiceTime.now())
                .setFirstResult(page * 10).setMaxResults(10).getResultList();
        return cards(viewer,room,polls);
    }

    @Transactional(readOnly=true)
    public Card get(Member viewer,String code,long id) {
        ChatRoom room = access.room(viewer,code);
        ChatPoll poll = found(em.createQuery("from ChatPoll p where p.room=:room and p.id=:id and p.meetingAt is not null",ChatPoll.class)
                .setParameter("room",room).setParameter("id",id).getSingleResultOrNull());
        return cards(viewer,room,List.of(poll)).get(0);
    }

    private List<Card> cards(Member viewer,ChatRoom room,List<ChatPoll> polls) {
        if (polls.isEmpty()) return List.of();
        Map<Long, List<Reply>> replies = em.createQuery("""
                select a.poll.id, a.member.name, a.answer, case when a.member = :me then true else false end
                from MeetingAttendance a where a.poll in :polls
                and exists (select c.room.id from ChatRoomMember c where c.room = :room and c.member = a.member)
                order by a.id
                """, Reply.class).setParameter("polls", polls).setParameter("room", room).setParameter("me", viewer)
                .getResultList().stream().collect(Collectors.groupingBy(Reply::poll));
        return polls.stream().map(p -> new Card(p.getId(), p.getTitle() + " · " + p.getOptions().get(p.getChosenOption()),
                p.getMeetingAt(), manager(viewer, p), p.getMeetingRevision(), p.getMeetingNotes(),
                replies.getOrDefault(p.getId(), List.of()), p.getSeriesRoot()==null && p.getRepeatWeeks()==0)).toList();
    }

    private ChatPoll lock(Member viewer, String code, long id) {
        ChatRoom room = access.room(viewer, code);
        return found(em.createQuery("from ChatPoll p where p.room = :room and p.id = :id and p.meetingAt is not null", ChatPoll.class)
                .setParameter("room", room).setParameter("id", id).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull());
    }

    private boolean manager(Member viewer, ChatPoll poll) {
        return poll.getRoom().canManage(viewer) || viewer.getId().equals(poll.getCreatorId());
    }

    public List<RoomNotice> repeat(Member viewer,String code,long id,int weeks) {
        require(weeks>=1 && weeks<=12, "1~12주 사이로 선택해 주세요.");
        ChatPoll original = lock(viewer,code,id);
        allowed(manager(viewer,original));
        if (original.getRepeatWeeks()==weeks) return List.of();
        require(original.getSeriesRoot()==null && original.getRepeatWeeks()==0,"이미 반복 설정된 약속입니다.");
        require(original.getMeetingAt().plusWeeks(1).isAfter(ServiceTime.now()),"다음 약속 시각이 이미 지났습니다.");
        original.setRepeatWeeks(weeks);
        ArrayList<RoomNotice> notices = new ArrayList<>();
        for (int i=1;i<=weeks;i++) {
            ChatPoll copy = new ChatPoll(original.getRoom(),original.getTitle(),original.getEndsAt(),original.getOptions());
            copy.createdBy(viewer.getId());
            copy.setSeriesRoot(id);
            copy.confirm(original.getChosenOption(),original.getMeetingAt().plusWeeks(i));
            em.persist(copy);
            notices.add(notice(copy, "반복 모임 · 참석 여부를 알려 주세요", copy.getMeetingAt(), false));
        }
        return notices;
    }

    public void reply(Member viewer, String code, long id, String answer) {
        require(Set.of("YES", "NO", "MAYBE").contains(answer), "참석 여부를 선택해 주세요.");
        ChatPoll poll = lock(viewer, code, id);
        MeetingAttendance row = em.createQuery("from MeetingAttendance a where a.poll = :poll and a.member = :me",
                MeetingAttendance.class)
                .setParameter("poll", poll).setParameter("me", viewer).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull();
        if (row == null) {
            row = new MeetingAttendance();
            row.member = viewer;
            row.poll = poll;
            row.answer = answer;
            em.persist(row);
        } else row.answer = answer;
    }

    public Optional<RoomNotice> edit(Member viewer, String code, long id, Long revision, String notes, LocalDateTime at) {
        ChatPoll poll = lock(viewer, code, id);
        if (!Objects.equals(revision, poll.getMeetingRevision()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 참여자가 수정했습니다. 작성한 내용을 복사한 뒤 새로고침해 주세요.");
        require(notes != null && notes.length() <= 8000, "회의록은 8,000자까지 입력할 수 있습니다.");
        Optional<RoomNotice> change = Optional.empty();
        if (at != null && !at.equals(poll.getMeetingAt())) {
            allowed(manager(viewer, poll));
            LocalDateTime now = ServiceTime.now();
            at = at.withSecond(0).withNano(0);
            require(at.isAfter(now) && at.isBefore(now.plusYears(5)), "5년 이내의 미래 시각을 선택해 주세요.");
            if (!at.equals(poll.getMeetingAt())) change = Optional.of(notice(poll, "약속 변경", at, false));
        }
        poll.editMeeting(notes, at == null ? poll.getMeetingAt() : at);
        return change;
    }

    public Optional<RoomNotice> requestReplies(long id) {
        ChatPoll poll = em.find(ChatPoll.class,id,LockModeType.PESSIMISTIC_WRITE);
        LocalDateTime now = ServiceTime.now();
        if(poll==null || poll.getResponseDueAt()==null || poll.getResponseDueAt().isAfter(now)) return Optional.empty();
        poll.responseRequested();
        if (poll.getMeetingAt()==null || !poll.getMeetingAt().isAfter(now.plusMinutes(30))) return Optional.empty();
        List<Member> members = em.createQuery("""
                select c.member from ChatRoomMember c where c.room=:room and not exists
                (select a.id from MeetingAttendance a where a.poll=:poll and a.member=c.member)
                """,Member.class).setParameter("room",poll.getRoom()).setParameter("poll",poll).getResultList();
        return Optional.of(new RoomNotice(members,"참석 여부를 알려 주세요 · "+poll.getTitle(),Group.MEETING,
                poll.getRoom().getRoomId(),poll.getId().toString()));
    }

    public Optional<RoomNotice> remind(long id) {
        ChatPoll poll = em.find(ChatPoll.class, id, LockModeType.PESSIMISTIC_WRITE);
        LocalDateTime now = ServiceTime.now();
        if (poll == null || poll.getMeetingRemindedAt() != null || poll.getMeetingAt() == null
                || !poll.getMeetingAt().isAfter(now) || poll.getMeetingAt().isAfter(now.plusMinutes(30))) return Optional.empty();
        RoomNotice reminder = notice(poll, "곧 시작하는 약속", poll.getMeetingAt(), true);
        poll.reminded(now);
        return Optional.of(reminder);
    }

    private RoomNotice notice(ChatPoll poll, String prefix, LocalDateTime at, boolean skipDeclined) {
        ChatRoom room = poll.getRoom();
        List<Member> recipients = em.createQuery("""
                select c.member from ChatRoomMember c where c.room = :room and (:skip = false or not exists
                (select a.id from MeetingAttendance a where a.poll = :poll and a.member = c.member and a.answer = 'NO'))
                """, Member.class).setParameter("room", room).setParameter("skip", skipDeclined).setParameter("poll", poll).getResultList();
        String message = prefix + " · " + poll.getTitle() + " · " + at.toString().replace('T', ' ');
        return new RoomNotice(recipients, message, Group.MEETING, room.getRoomId(), poll.getId().toString());
    }
}

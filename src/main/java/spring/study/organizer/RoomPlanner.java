package spring.study.organizer;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.*;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomPlanner {
    private final EntityManager em;

    public record Room(String roomId, String name, String placement, boolean bypassQuiet, String notice, String noticeId) {}
    public record Settings(String placement, Boolean bypassQuiet) {}
    public record Message(String id, String text) {}
    public record Schedule(String body, LocalDateTime at) {}
    public record Meeting(long pollId, int option, LocalDateTime at) {}

    public void settings(ChatRoomMember mine, Settings request) {
        if (request.placement() != null) {
            if (!Set.of("NORMAL", "PINNED", "ARCHIVED").contains(request.placement()))
                throw new IllegalArgumentException("채팅방 표시 방식을 확인해 주세요.");
            mine.setPlacement(request.placement());
        }
        if (request.bypassQuiet() != null) mine.setBypassQuiet(request.bypassQuiet());
    }

    @Transactional(readOnly = true)
    public List<Room> list(Member owner, List<ChatRoomRow> directory) {
        HashMap<Long, String> names = new HashMap<>();
        for (ChatRoomRow row : directory) {
            String title = row.room().groupName();
            names.put(row.room().getId(), title == null || title.isBlank() ? row.previewName() : title);
        }
        HashMap<Long, ChatMessage> notices = new HashMap<>();
        for (ChatMessage message : em.createQuery("""
                select m from message m join m.room r where r.noticeId=m.id and m.status=:status
                and exists (select c.room.id from ChatRoomMember c where c.room=r and c.member=:member)
                and not exists (select h.id from ChatMessageHidden h where h.message=m and h.member=:member)
                """, ChatMessage.class).setParameter("status", ChatMessageStatus.ACTIVE).setParameter("member", owner).getResultList()) {
            if (!message.isCensored()) notices.put(message.getRoom().getId(), message);
        }
        return em.createQuery("""
                select c from ChatRoomMember c join fetch c.room r where c.member=:member order by r.lastChatTime desc,r.id desc
                """, ChatRoomMember.class).setParameter("member", owner).getResultList().stream().map(mine -> {
            ChatRoom room = mine.getRoom();
            ChatMessage notice = notices.get(room.getId());
            return new Room(room.getRoomId(), names.getOrDefault(room.getId(), "채팅방"),
                    Objects.requireNonNullElse(mine.getPlacement(), "NORMAL"), mine.isBypassQuiet(),
                    notice == null ? null : notice.displayMessage(), notice == null ? null : notice.getId());
        }).sorted(Comparator.comparingInt(row -> switch (row.placement()) {
            case "PINNED" -> 0;
            case "ARCHIVED" -> 2;
            default -> 1;
        })).toList();
    }

    @Transactional(readOnly = true)
    public List<Message> noticeCandidates(Member owner, ChatRoom room) {
        return em.createQuery("""
                select m from message m where m.room=:room and m.status=:active and m.type=:talk
                and (m.member=:member or :admin=true)
                and not exists (select h.id from ChatMessageHidden h where h.message=m and h.member=:member)
                order by m.registerTime desc,m.id desc
                """, ChatMessage.class).setParameter("room", room).setParameter("active", ChatMessageStatus.ACTIVE)
                .setParameter("talk", MessageType.TALK).setParameter("member", owner).setParameter("admin", owner.getRole() == Role.ADMIN)
                .setMaxResults(30).getResultList().stream().filter(m -> !m.isCensored())
                .map(m -> new Message(m.getId(), m.displayMessage())).toList();
    }

    @Transactional(readOnly = true)
    public List<Long> confirmable(Member owner, List<ChatPoll> polls) {
        return polls.stream().filter(poll -> poll.getMeetingAt() == null && mayConfirm(owner, poll))
                .map(ChatPoll::getId).toList();
    }

    private boolean mayConfirm(Member owner, ChatPoll poll) {
        return poll.getRoom().canManage(owner) || allowed(owner, poll.getCreatorId());
    }

    private boolean allowed(Member viewer, Long author) {
        return viewer.getRole() == Role.ADMIN || viewer.getId().equals(author);
    }

    public void notice(Member owner, ChatRoom room, String id) {
        ChatMessage previous = room.getNoticeId() == null ? null : em.find(ChatMessage.class, room.getNoticeId());
        if (previous != null && previous.getStatus() == ChatMessageStatus.ACTIVE && !previous.isCensored()
                && !allowed(owner, previous.getMember().getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "기존 공지는 작성자나 관리자만 바꿀 수 있습니다.");
        if (id != null && !id.isBlank()) {
            ChatMessage msg = em.find(ChatMessage.class, id);
            if (msg == null || !msg.getRoom().getId().equals(room.getId()) || msg.getType() != MessageType.TALK
                    || msg.getStatus() != ChatMessageStatus.ACTIVE || msg.isCensored() || !allowed(owner, msg.getMember().getId())
                    || em.createQuery("select count(h) from ChatMessageHidden h where h.message=:msg and h.member=:member", Long.class)
                    .setParameter("msg", msg).setParameter("member", owner).getSingleResult() != 0)
                throw new IllegalArgumentException("공지로 지정할 수 없는 메시지입니다.");
            room.setNoticeId(id);
        } else room.setNoticeId(null);
    }

    public void schedule(Member owner, String code, Schedule request) {
        LocalDateTime now = ServiceTime.now();
        if (request.at() == null || !request.at().isAfter(now) || request.at().isAfter(now.plusYears(1))
                || request.body() == null || request.body().isBlank() || request.body().length() > 255)
            throw new IllegalArgumentException("1년 이내의 전송 시각과 1~255자의 내용을 입력해 주세요.");
        if (em.createQuery("select count(s) from ScheduledChat s where s.owner=:member", Long.class)
                .setParameter("member", owner).getSingleResult() >= 100)
            throw new IllegalArgumentException("예약은 100개까지 가능합니다.");
        em.persist(new ScheduledChat(owner, code, request.body().strip(), request.at()));
    }

    public void confirm(Member owner, ChatPoll poll, Meeting choice) {
        if (!mayConfirm(owner, poll)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (poll.getMeetingAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 확정된 약속입니다.");
        if (!poll.isClosed(LocalDateTime.now()) || choice.at() == null || !choice.at().isAfter(ServiceTime.now())
                || choice.at().isAfter(ServiceTime.now().plusYears(5)) || choice.option() < 0 || choice.option() >= poll.getOptions().size())
            throw new IllegalArgumentException("종료된 투표의 선택지와 미래 시각을 확인해 주세요.");
        int[] counts = new int[poll.getOptions().size()];
        for (ChatPollVote vote : poll.getVotes()) counts[vote.getOptionIndex()]++;
        if (counts[choice.option()] == 0 || counts[choice.option()] != Arrays.stream(counts).max().orElse(0))
            throw new IllegalArgumentException("최다 득표 항목을 선택해 주세요.");
        poll.confirm(choice.option(), choice.at().withSecond(0).withNano(0));
    }
}

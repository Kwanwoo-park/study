package spring.study.organizer.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.entity.ChatPoll;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatPollService;
import spring.study.chat.service.ChatPollVoteService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.RoomPlanner;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomPlannerApiFacade {
    private final RoomPlanner planner;
    private final ChatRoomService rooms;
    private final ChatRoomMemberService participants;
    private final ChatPollService polls;
    private final ChatPollVoteService votes;
    private final NotificationService notifications;

    @Transactional(readOnly = true)
    public List<RoomPlanner.Room> list(Member owner) {
        return planner.list(owner, participants.directory(owner));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(Member owner, String code) {
        ChatRoom room = participants.requireMembership(owner, rooms.find(code)).getRoom();
        if (owner.isAccessBlocked()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "채팅방 참여자만 투표를 이용할 수 있습니다.");
        }
        List<ChatPoll> questions = polls.list(room);
        List<Long> canConfirm = planner.confirmable(owner, questions);
        return Map.of("messages", planner.noticeCandidates(owner, room),
                "polls", votes.results(questions, owner), "canConfirm", canConfirm);
    }

    private ChatRoomMember lockMembership(Member owner, String code) {
        return participants.requireMembership(owner, rooms.findForUpdate(code));
    }

    public void settings(Member owner, String code, RoomPlanner.Settings request) {
        planner.settings(lockMembership(owner, code), request);
    }

    public void notice(Member owner, String code, String id) {
        planner.notice(owner, lockMembership(owner, code).getRoom(), id);
    }

    public void schedule(Member owner, String code, RoomPlanner.Schedule request) {
        lockMembership(owner, code);
        planner.schedule(owner, code, request);
    }

    public void confirm(Member owner, String code, RoomPlanner.Meeting choice) {
        ChatRoom room = lockMembership(owner, code).getRoom();
        ChatPoll poll = polls.lock(choice.pollId(), room);
        planner.confirm(owner, poll, choice);
        String message = "약속 확정 · " + poll.getTitle() + " · " + poll.getMeetingAt().toString().replace('T', ' ');
        for (ChatRoomMember recipient : participants.find(room)) {
            notifications.createUngrouped(recipient.getMember(), message, Group.MEETING, code)
                    .setTargetId(poll.getId().toString());
        }
    }
}

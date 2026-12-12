package spring.study.chat.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.ui.Model;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatMessageService;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChatPageFacade {
    private final JwtManager jwtManager;
    private final ChatRoomService roomService;
    private final ChatMessageService messageService;
    private final ChatRoomMemberService roomMemberService;

    public String chatList(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/chat/chatList";

        model.addAttribute("profile", member.getProfile());
        model.addAttribute("email", member.getEmail());

        if (member.getRole().equals(Role.ADMIN)) {
            model.addAttribute("roomList", roomService.adminRooms());
            return "chat/adminChatList";
        }
        else {
            List<ChatRoom> list = roomMemberService.find(member);

            model.addAttribute("roomList", list);
            model.addAttribute("member", roomMemberService.findMember(list, member));
            model.addAttribute("unreadCount", unReadCount(member, list));

            return "chat/chatList";
        }
    }

    public String chatRoom(String roomId, Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/chat/chatRoom?roomId=" + roomId;

        ChatRoom room = roomService.find(roomId);

        if (room == null)
            return "redirect:/chat/chatList";

        boolean participant = roomMemberService.exist(member, room);
        if (!participant && !room.allowsJoin(member)) return "redirect:/chat/chatList";

        List<ChatRoomMember> participants = roomMemberService.find(room);
        model.addAttribute("room", room.getRoomId());
        model.addAttribute("member", member.getEmail());
        model.addAttribute("isAdmin", member.getRole() == Role.ADMIN);
        model.addAttribute("flag", !participant);
        model.addAttribute("participantNames", getParticipantNames(participants, member));
        model.addAttribute("audioCallAvailable", participant && participants.size() >= 2);

        return "chat/chatRoom";
    }

    private List<String> getParticipantNames(List<ChatRoomMember> participants, Member currentMember) {
        List<String> names = new ArrayList<>(participants.stream()
                .map(roomMember -> roomMember.getMember().getName())
                .toList());

        if (!names.contains(currentMember.getName())) {
            names.add(currentMember.getName());
        }

        return names;
    }

    private Map<String, Long> unReadCount(Member member, List<ChatRoom> rooms) {
        Map<String, Long> unreadCountMap = new HashMap<>();

        for (ChatRoom room : rooms) {
            ChatRoomMember roomMember = roomMemberService.find(member, room);
            LocalDateTime lastReadAt = roomMember == null ? null : roomMember.getLastReadAt();

            long unreadCount = messageService.countUnread(room, member, lastReadAt);

            unreadCountMap.put(room.getRoomId(), unreadCount);
        }

        return unreadCountMap;
    }
}

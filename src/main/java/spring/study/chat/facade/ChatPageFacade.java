package spring.study.chat.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.ArrayList;
import java.util.List;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChatPageFacade {
    private final JwtManager jwtManager;
    private final ChatRoomService roomService;
    private final ChatRoomMemberService roomMemberService;

    public String chatList(Model model, String query, int page, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/chat/chatList";

        model.addAttribute("profile", member.getProfile());
        model.addAttribute("email", member.getEmail());

        if (member.getRole() == Role.ADMIN) {
            var result = roomService.adminRooms(query, page);
            model.addAttribute("roomList", result.getContent());
            model.addAttribute("query", query);
            model.addAttribute("page", page);
            model.addAttribute("offset", result.getPageable().getOffset());
            model.addAttribute("hasNext", result.hasNext());
            return "chat/adminChatList";
        }

        model.addAttribute("roomList", roomMemberService.directory(member));
        return "chat/chatList";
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
}

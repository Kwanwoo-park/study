package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.ArrayList;
import java.util.List;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChatViewFacade {
    private final JwtManager jwtManager;
    private final ChatRoomService roomService;
    private final ChatRoomMemberService roomMemberService;
    private final ChatMessageService messages;

    public String chatList(Model model, String query, int page) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/chat/chatList";

        MemberNavigation.addTo(model, member);

        if (member.getRole() == Role.ADMIN) {
            Slice<AdminChatRoom> result = roomService.adminRooms(query, page);
            model.addAttribute("roomList", result.getContent());
            model.addAttribute("query", query);
            model.addAttribute("page", page);
            model.addAttribute("offset", result.getPageable().getOffset());
            model.addAttribute("hasNext", result.hasNext());
            return "chat/adminChatList";
        }

        model.addAttribute("roomList", roomMemberService.directory(member));
        model.addAttribute("hiddenPreviews", messages.hiddenPreviews(member));
        return "chat/chatList";
    }

    public String chatRoom(String roomId, Model model, boolean joinedOnly) {
        Member member = jwtManager.getLoginMember();
        if (member == null && joinedOnly) return "redirect:/member/login?url=/chat/chatList";
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/chat/chatRoom?roomId=" + roomId;

        ChatRoom room = roomService.find(roomId);
        boolean participant = room != null && roomMemberService.exist(member, room);
        if (joinedOnly && !participant) return "redirect:/chat/chatList?unavailable=true";
        if (room == null || (!participant && !room.allowsJoin(member))) return "redirect:/chat/chatList";

        List<ChatRoomMember> participants = roomMemberService.find(room);
        model.addAttribute("room", room.getRoomId());
        model.addAttribute("member", member.getEmail());
        model.addAttribute("isAdmin", member.getRole() == Role.ADMIN);
        model.addAttribute("flag", !participant);
        model.addAttribute("participantNames", getParticipantNames(participants, member));
        model.addAttribute("audioCallAvailable", participants.size() + (participant ? 0 : 1) >= 2);
        model.addAttribute("groupRoom", room.groupName() != null);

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

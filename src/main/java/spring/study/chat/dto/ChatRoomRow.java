package spring.study.chat.dto;

import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.stream.Collectors;

public record ChatRoomRow(ChatRoom room, List<Member> participants, long unreadCount, String firstReplyId) {
    public ChatRoomRow(ChatRoom room, List<Member> participants, long unreadCount) {
        this(room,participants,unreadCount,null);
    }

    public List<Member> preview() {
        return participants.subList(0, Math.min(4, participants.size()));
    }

    public String previewName() {
        return preview().stream().map(Member::getName).collect(Collectors.joining(" "));
    }

    public String title() {
        if (room.groupName() != null && !room.groupName().isBlank()) return room.groupName();
        return participants.isEmpty() ? "1대1 대화" : previewName();
    }

    public String searchNames() {
        return participants.stream().map(Member::getName).collect(Collectors.joining(" "));
    }

    public String profileClass(int index) {
        return switch (participants.size()) {
            case 1 -> "profile";
            case 2 -> "profile2";
            case 3 -> index == 2 ? "profile1" : "profile3";
            default -> "profile3";
        };
    }
}

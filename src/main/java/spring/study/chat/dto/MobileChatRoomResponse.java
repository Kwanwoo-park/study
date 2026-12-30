package spring.study.chat.dto;

import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;

public record MobileChatRoomResponse(String roomId, String name, String lastMessage, LocalDateTime lastChatTime,
                                     long unreadCount, List<ChatMemberSummary> participants, String groupName,
                                     int participantCount, boolean showParticipantCount) {
    public static MobileChatRoomResponse from(ChatRoom room, List<Member> participants, long unreadCount) {
        return from(new ChatRoomRow(room, participants, unreadCount), false);
    }

    public static MobileChatRoomResponse from(ChatRoomRow row, boolean hidden) {
        ChatRoom room = row.room();
        return new MobileChatRoomResponse(
                room.getRoomId(),
                row.title(),
                hidden ? null : room.getLastMessage(),
                room.getLastChatTime(),
                row.unreadCount(),
                row.participants().stream().map(ChatMemberSummary::from).toList(),
                room.groupName(),
                row.participantCount(),
                row.showParticipantCount()
        );
    }
}

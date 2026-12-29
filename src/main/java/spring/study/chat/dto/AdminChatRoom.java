package spring.study.chat.dto;

import spring.study.chat.entity.ChatRoom;

public record AdminChatRoom(String roomId, String name, Long participantCount) {
    public AdminChatRoom(String roomId, String name, Long participantCount, Boolean directRoom) {
        this(roomId, ChatRoom.isDirect(directRoom, name) ? "1대1 대화" : name, participantCount);
    }
}

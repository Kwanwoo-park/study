package spring.study.chat.dto;

import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageStatus;

import java.time.LocalDateTime;

public record ChatMessageEventDto(
        String action, String id, String roomId, String message, ChatMessageStatus status,
        LocalDateTime updateTime, boolean editedByAdmin, boolean deletedByAdmin
) {
    public static ChatMessageEventDto updated(ChatMessage message) {
        return from("UPDATED", message, message.getMessage());
    }

    public static ChatMessageEventDto deletedForAll(ChatMessage message) {
        return from("DELETED_FOR_ALL", message, message.displayMessage());
    }

    private static ChatMessageEventDto from(String action, ChatMessage message, String content) {
        return new ChatMessageEventDto(
                action,
                message.getId(),
                message.getRoom().getRoomId(),
                content,
                message.getStatus(),
                message.getUpdateTime(),
                message.isEditedByAdmin(),
                message.isDeletedByAdmin()
        );
    }
}

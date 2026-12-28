package spring.study.chat.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.MessageType;
import spring.study.chat.entity.ChatMessageStatus;

import java.time.LocalDateTime;
import java.util.List;

@Getter
public class ChatMessageResponseDto {
    private String id;
    private String replyToId;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long sharedBoardId;
    private String message;
    private MessageType type;
    private ChatMemberSummary member;
    private LocalDateTime registerTime;
    private LocalDateTime updateTime;
    private ChatMessageStatus status;
    private boolean edited;
    private boolean censored;
    private boolean editedByAdmin;
    private boolean deletedByAdmin;
    @Setter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<String> list;

    public ChatMessageResponseDto(ChatMessage entity) {
        this(entity.getId(), entity.getReplyToId(), entity.getSharedBoardId(), entity.getMessage(),
                entity.getType(), ChatMemberSummary.from(entity.getMember()), entity.getRegisterTime(),
                entity.getUpdateTime(), entity.getStatus(), entity.isEdited(), entity.isEditedByAdmin(),
                entity.isDeletedByAdmin());
    }

    public ChatMessageResponseDto(String id, String replyToId, Long sharedBoardId, String message,
                                  MessageType type, ChatMemberSummary member, LocalDateTime registerTime,
                                  LocalDateTime updateTime, ChatMessageStatus status, boolean edited,
                                  boolean editedByAdmin, boolean deletedByAdmin) {
        this.id = id;
        this.replyToId = replyToId;
        this.sharedBoardId = status == ChatMessageStatus.DELETED_FOR_ALL ? null : sharedBoardId;
        this.message = ChatMessage.displayMessage(message, status, deletedByAdmin);
        this.type = type;
        this.member = member != null && member.id() != null ? member : null;
        this.registerTime = registerTime;
        this.updateTime = updateTime;
        this.status = status == null ? ChatMessageStatus.ACTIVE : status;
        this.edited = edited;
        this.censored = ChatMessage.CENSORED_MESSAGE.equals(message);
        this.editedByAdmin = editedByAdmin;
        this.deletedByAdmin = deletedByAdmin;
    }

    public boolean hasVisibleImages() {
        return type == MessageType.IMAGE && status != ChatMessageStatus.DELETED_FOR_ALL;
    }

}

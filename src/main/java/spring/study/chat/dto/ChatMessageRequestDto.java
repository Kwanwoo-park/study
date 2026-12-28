package spring.study.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMessageRequestDto {
    private String id;
    private String replyToId;
    private Long sharedBoardId;
    private String message;
    private MessageType type;
    private String email;
    private String roomId;
    @JsonIgnore
    private ChatRoom room;
    @JsonIgnore
    private Member member;
    private LocalDateTime registerTime;
    private List<String> list;

    @Builder
    public ChatMessageRequestDto(String id, String message, MessageType type, String roomId, String email, ChatRoom room,
                                 LocalDateTime registerTime, Member member, List<String> list, String replyToId, Long sharedBoardId) {
        this.id = id;
        this.replyToId = replyToId;
        this.sharedBoardId = sharedBoardId;
        this.message = message;
        this.type = type;
        this.email = email;
        this.roomId = roomId;
        this.room = room;
        this.member = member;
        this.registerTime = registerTime;
        this.list = list;
    }

    // The consumer attaches entities for persistence. STOMP only needs the sender summary.
    @JsonProperty(value = "member", access = JsonProperty.Access.READ_ONLY)
    public ChatMemberSummary sender() {
        return ChatMemberSummary.from(member);
    }

    public ChatMessage toEntity() {
        return ChatMessage.builder()
                .id(id)
                .replyToId(replyToId)
                .sharedBoardId(sharedBoardId)
                .message(message)
                .type(type)
                .member(member)
                .room(room)
                .build();
    }

}

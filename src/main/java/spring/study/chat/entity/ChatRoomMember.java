package spring.study.chat.entity;

import jakarta.persistence.*;
import lombok.*;
import spring.study.member.entity.Member;

import java.io.Serializable;
import java.time.LocalDateTime;

@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Setter
@Entity
@IdClass(ChatRoomMemberId.class)
public class ChatRoomMember implements Serializable {
    @Id @JoinColumn(name = "member_id")
    @ManyToOne
    private Member member;

    @Id @JoinColumn(name = "room_id")
    @ManyToOne
    private ChatRoom room;

    private LocalDateTime lastReadAt;
    private String lastReadId;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean pushMuted;

    @Column(name = "placement", length = 10)
    private String placement;

    @Column(name = "bypass_quiet", nullable = false, columnDefinition = "boolean default false")
    private boolean bypassQuiet;

    @Builder
    public ChatRoomMember(Member member, ChatRoom room) {
        this.member = member;
        this.room = room;
    }

    public void addMember(Member member) {
        member.getChatRoomMembers().add(this);
    }

    public void addRoom(ChatRoom room) {
        room.getChatRoomMembers().add(this);
    }

    public void markRead(LocalDateTime readAt) {
        this.lastReadAt = readAt;
    }
}

package spring.study.chat.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import spring.study.member.entity.Member;

import java.io.Serializable;
import java.time.LocalDateTime;

@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Setter
@Entity
@DynamicUpdate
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

    @JsonIgnore
    @Column(name = "title_alias", length = 80)
    private String titleAlias;

    @JsonIgnore
    @CreationTimestamp
    @Column(name = "joined_at", updatable = false)
    private LocalDateTime joinedAt;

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

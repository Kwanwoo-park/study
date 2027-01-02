package spring.study.chat.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.data.annotation.LastModifiedDate;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@EqualsAndHashCode(of = {"id"})
@NoArgsConstructor
@Getter
@Setter
@Entity(name = "room")
@DynamicUpdate
public class ChatRoom implements Serializable {
    private static final Pattern LEGACY_DIRECT_NAME = Pattern.compile("[^\\s@]+@[^\\s@]+ [^\\s@]+@[^\\s@]+");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Column(name = "roomId", unique = true)
    private String roomId;

    @NotNull
    private String name;

    @NotNull
    private Long count;

    @JsonIgnore
    @Column(name = "direct_room")
    private Boolean directRoom;

    @JsonIgnore
    private Long hostId;

    @JsonIgnore
    private Long deputyId;

    @JsonIgnore
    @Column(name = "direct_pair", length = 42, unique = true)
    private String directPair;

    public static String pair(long a, long b) {
        return Math.min(a,b) + ":" + Math.max(a,b);
    }

    @Column(length = 500)
    private String announcement;

    @Column(name = "notice_id", length = 80)
    private String noticeId;

    @Column(name = "lastMessage")
    private String lastMessage;

    @LastModifiedDate
    private LocalDateTime lastChatTime;

    @JsonIgnore
    @OneToMany(mappedBy = "room")
    private List<ChatMessage> messages = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "room")
    private List<ChatRoomMember> chatRoomMembers = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "room", cascade = CascadeType.REMOVE)
    private List<ChatPoll> polls = new ArrayList<>();

    @Builder
    public ChatRoom(Long id, String roomId, String name, Long count) {
        this.id = id;
        this.roomId = roomId;
        this.name = name;
        this.count = count;
    }

    public void addChatRoomMembers(ChatRoomMember chatRoomMember) {
        chatRoomMember.addRoom(this);
    }

    public void addMessage(ChatMessage message) {
        message.addRoom(this);
    }

    public void addCount() {
        ++this.count;
    }

    public void subCount() {
        --this.count;
    }

    public boolean allowsJoin(Member member) {
        return member.getRole() == Role.ADMIN || !directChat() || belongsToPair(member.getId(), member.getEmail());
    }

    // An administrator joining a direct chat does not become the other party.
    public boolean belongsToPair(Long id, String email) {
        if (directPair != null) return directPair.startsWith(id + ":") || directPair.endsWith(":" + id);
        // Keep invitation links issued before pair IDs were introduced.
        return email != null && (name.startsWith(email + " ") || name.endsWith(" " + email));
    }

    public boolean canManage(Member participant) {
        return participant.getRole() == Role.ADMIN || participant.getId().equals(hostId) || participant.getId().equals(deputyId);
    }

    public boolean canDelegate(Member participant) {
        return groupName() != null && (participant.getRole() == Role.ADMIN || participant.getId().equals(hostId));
    }

    public boolean canRename(Member participant) {
        return !directChat() && (participant.getId().equals(hostId) || participant.getId().equals(deputyId));
    }

    public void renameGroup(String title) {
        if (directChat()) throw new IllegalStateException("1대1 대화에는 공통 제목이 없습니다.");
        // Explicitly mark legacy groups before a new name can affect legacy pair detection.
        directRoom = false;
        name = title;
    }

    // null identifies a direct room. An empty group title uses participant names.
    public String groupName() {
        return directChat() ? null : name;
    }

    // Legacy direct rooms store both addresses in the field used for lookup only.
    public String getName() {
        return publicName(directRoom, name);
    }

    public static String publicName(Boolean directRoom, String name) {
        if (isDirect(directRoom, name)) return "1대1 대화";
        return name == null || name.isBlank() ? "단체 채팅방" : name;
    }

    private boolean directChat() {
        return isDirect(directRoom, name);
    }

    public static boolean isDirect(Boolean directRoom, String name) {
        return directRoom != null ? directRoom : name != null && LEGACY_DIRECT_NAME.matcher(name).matches();
    }
}

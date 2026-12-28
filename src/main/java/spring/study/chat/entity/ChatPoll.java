package spring.study.chat.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "chat_poll", indexes = {@Index(name = "idx_chat_poll_room_id", columnList = "room_id,id"),
        @Index(name="idx_poll_response",columnList="response_due_at")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatPoll {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private ChatRoom room;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(name = "ends_at", nullable = false)
    private LocalDateTime endsAt;

    @ElementCollection
    @CollectionTable(name = "chat_poll_option", joinColumns = @JoinColumn(name = "poll_id"))
    @OrderColumn(name = "option_index")
    @Column(name = "label", nullable = false, length = 80)
    @BatchSize(size = 20)
    private List<String> options = new ArrayList<>();

    @OneToMany(mappedBy = "poll", cascade = CascadeType.REMOVE)
    private List<ChatPollVote> votes = new ArrayList<>();

    public ChatPoll(ChatRoom room, String title, LocalDateTime endsAt, List<String> options) {
        this.room = room;
        this.title = title;
        this.endsAt = endsAt;
        this.options.addAll(options);
    }

    public boolean isClosed(LocalDateTime now) {
        return !now.isBefore(endsAt);
    }

    @Column(name = "creator_id")
    private Long creatorId;
    @Column(name = "meeting_at")
    private LocalDateTime meetingAt;
    private Integer chosenOption;
    @lombok.Setter private Long seriesRoot;
    @lombok.Setter private int repeatWeeks;

    @Column(name = "meeting_notes", columnDefinition = "text")
    private String meetingNotes;

    @Column(name = "meeting_revision", nullable = false, columnDefinition = "bigint default 0")
    private long meetingRevision;

    @Column(name = "meeting_reminded_at")
    private LocalDateTime meetingRemindedAt;

    private LocalDateTime responseDueAt;

    private void planResponse(LocalDateTime at) {
        // Do not ask twice at confirmation or overlap the final 30-minute reminder.
        LocalDateTime earliest = spring.study.common.time.ServiceTime.now().plusHours(1);
        LocalDateTime next = at.minusDays(1);
        if(next.isBefore(earliest)) next=earliest;
        responseDueAt=next.isBefore(at.minusMinutes(30)) ? next : null;
    }

    public void responseRequested() { responseDueAt=null; }

    public void editMeeting(String notes, LocalDateTime at) {
        if (!at.equals(meetingAt)) {
            meetingRemindedAt = null;
            planResponse(at);
        }
        meetingNotes = notes;
        meetingAt = at;
        meetingRevision++;
    }

    public void reminded(LocalDateTime now) { meetingRemindedAt = now; }

    public void createdBy(Long id) { creatorId = id; }

    public void confirm(int index, LocalDateTime at) {
        chosenOption = index;
        planResponse(at);
        meetingAt = at;
    }
}

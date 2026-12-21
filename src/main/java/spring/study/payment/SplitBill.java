package spring.study.payment;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "split_bill", uniqueConstraints =
        @UniqueConstraint(name = "uk_split_request", columnNames = {"owner_id", "request_key"}),
        indexes = @Index(name = "idx_split_room", columnList = "room_id,id"))
class SplitBill {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id") @OnDelete(action = OnDeleteAction.CASCADE) ChatRoom room;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id") @OnDelete(action = OnDeleteAction.CASCADE) Member owner;

    @Column(name = "request_key", length = 36, nullable = false) String requestKey;
    @Column(length = 32, nullable = false) String payoutAccount;
    @Column(length = 60, nullable = false) String title;
    @Column(nullable = false) long total;
    @Column(nullable = false) int headcount;
    @Column(nullable = false) LocalDateTime createdAt;
    LocalDateTime closedAt;
    LocalDateTime remindedAt;
    Long meetingId;

    @OneToMany(mappedBy = "bill", cascade = CascadeType.PERSIST)
    @OrderBy("id") List<SplitShare> shares = new ArrayList<>();

    // The organizer pays their own share plus any rounding remainder.
    long each() { return total / headcount; }
    long ownShare() { return total - each() * (headcount - 1); }
}

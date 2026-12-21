package spring.study.payment;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.account.entity.AccountTransaction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "support_payment", uniqueConstraints =
        @UniqueConstraint(name = "uk_support_request", columnNames = {"sender_id", "request_key"}),
        indexes = {@Index(name = "idx_support_received", columnList = "recipient_id,transaction_id"),
                @Index(name = "idx_support_sent", columnList = "sender_id,transaction_id")})
class SupportPayment {
    @Id @Column(name = "transaction_id") Long id;
    @MapsId @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id") AccountTransaction payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id") @OnDelete(action = OnDeleteAction.CASCADE) Member sender;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id") @OnDelete(action = OnDeleteAction.CASCADE) Member recipient;

    @Column(name = "request_key", length = 36, nullable = false) String requestKey;
    @Column(length = 80, nullable = false) String message;
    Long boardId;
}

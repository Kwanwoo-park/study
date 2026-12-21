package spring.study.board.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.account.entity.AccountTransaction;
import spring.study.member.entity.Member;

/** Deleting a post or a member removes access, but preserves the account ledger. */
@Entity
@Table(name = "board_purchase", uniqueConstraints =
        @UniqueConstraint(name = "uk_board_purchase", columnNames = {"buyer_id", "board_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardPurchase {
    @Id
    @Column(name = "transaction_id")
    private Long transactionId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id")
    private AccountTransaction payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member buyer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "board_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Board board;

    public BoardPurchase(Board board, Member buyer, AccountTransaction payment) {
        this.board = board;
        this.buyer = buyer;
        this.payment = payment;
    }
}

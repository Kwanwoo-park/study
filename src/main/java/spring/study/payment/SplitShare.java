package spring.study.payment;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.account.entity.AccountTransaction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "split_share", uniqueConstraints =
        @UniqueConstraint(name = "uk_split_member", columnNames = {"bill_id", "member_id"}),
        indexes = @Index(name = "idx_share_member", columnList = "member_id,bill_id"))
class SplitShare {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bill_id") @OnDelete(action = OnDeleteAction.CASCADE) SplitBill bill;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id") @OnDelete(action = OnDeleteAction.SET_NULL) Member member;
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", unique = true) AccountTransaction payment;
}

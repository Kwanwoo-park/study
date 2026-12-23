package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;

@Entity
@Table(name = "template_purchase", uniqueConstraints =
        {@UniqueConstraint(name = "uk_template_buyer", columnNames = {"buyer_id","edition"}),
        @UniqueConstraint(name = "uk_buyer_version", columnNames = {"buyer_id","version_key"})},
        indexes = @Index(name = "idx_template_sales", columnList = "seller_id,transaction_id"))
public class TemplatePurchase {
    @Id Long transactionId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    Member buyer;

    Long sellerId;
    Long sourceId;
    @Column(length = 36) String versionKey;
    Integer rating;
    @Column(length = 400) String review;
    @Column(length = 32) String refundAccount;
    @Column(length = 200) String refundReason;
    Long refundId;
    @Column(length = 36, nullable = false) String edition;
    @Column(length = 120, nullable = false) String title;
    @Column(nullable = false, columnDefinition = "LONGTEXT") String body;
    long price;
    LocalDateTime boughtAt;
}

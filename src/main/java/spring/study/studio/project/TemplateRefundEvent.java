package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.common.time.ServiceTime;

import java.time.LocalDateTime;

@Entity
@Table(indexes = @Index(name = "idx_refund_events", columnList = "order_id,id"))
class TemplateRefundEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    TemplatePurchase purchase;
    @Column(name = "action_name", length = 12, nullable = false) String action;
    @Column(length = 200) String reason;
    @Column(nullable = false) LocalDateTime happenedAt;

    protected TemplateRefundEvent() {}

    TemplateRefundEvent(TemplatePurchase purchase, String action, String reason) {
        this.purchase = purchase;
        this.action = action;
        this.reason = reason;
        happenedAt = ServiceTime.now();
    }
}

package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "plan_template", indexes = @Index(name = "idx_plan_owner", columnList = "owner_id,id"))
public class PlanTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "owner_id")
    Member owner;

    @Column(nullable = false, length = 120)
    String title;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    String body;

    @Version long revision;
    @Column(nullable = false) long price;
    @Column(length = 120) String preview;
    @Column(length = 32) String payoutAccount;

    @Column(length = 36) String versionKey;
    boolean paused;
    boolean starred;
    @Column(length = 120) String tags;
    @Column(updatable = false) long copies;

    void unpublish() {
        paused = false;
        shareKey = null;
        price = 0;
        preview = null;
        payoutAccount = null;
    }

    @Column(unique = true, length = 36)
    String shareKey;
}

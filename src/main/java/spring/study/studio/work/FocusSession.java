package spring.study.studio.work;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import java.time.LocalDateTime;

@Entity
@Table(name="focus_session", indexes={@Index(columnList="owner_id,ends_at"),@Index(name="idx_focus_group",columnList="rooftop,ends_at")})
public class FocusSession {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="owner_id") @OnDelete(action=OnDeleteAction.CASCADE) Member owner;
    int minutes;
    @Column(length=16) String sourceKind;
    Long sourceId;
    boolean rooftop;
    @Column(name="ends_at") LocalDateTime endsAt;
}

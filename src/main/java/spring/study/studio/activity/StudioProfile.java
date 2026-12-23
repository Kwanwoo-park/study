package spring.study.studio.activity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "studio_profile")
public class StudioProfile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    Member owner;

    @Column(length = 200, nullable = false) String intro;
    @Column(length = 100, nullable = false) String goal;
    boolean showActivity;
    boolean includePrivate;
    boolean includeRoom;
    @Column(length = 100) String sectionOrder;
    @Column(length = 1100) String extraPins;
    Long boardId;
    Long projectId;
    @Column(length = 36) String templateKey;
    @Column(length = 36) String challengeKey;
    @Version long revision;
}

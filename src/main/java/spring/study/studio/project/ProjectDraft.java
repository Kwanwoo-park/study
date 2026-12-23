package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

@Entity
public class ProjectDraft {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    WorkProject project;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "member_id")
    spring.study.member.entity.Member member;
    @Column(length = 36) String editKey;
    @Column(nullable = false,length = 120) String title;
    @Column(nullable = false,columnDefinition = "LONGTEXT") String body;
    long baseRevision;
    LocalDateTime modifiedAt;
}

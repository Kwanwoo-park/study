package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

@Entity
public class TemplateRevision {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    PlanTemplate template;
    @Column(nullable = false,length = 120) String title;
    @Column(nullable = false,columnDefinition = "LONGTEXT") String body;
    @Column(length = 36) String versionKey;
    LocalDateTime savedAt;
}

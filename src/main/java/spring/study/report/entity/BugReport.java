package spring.study.report.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.common.entity.BasetimeEntity;
import spring.study.member.entity.Member;

@Entity
@Table(name = "bug_report")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BugReport extends BasetimeEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member reporter;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(length = 100)
    private String screen;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(length=36)
    private String traceId;

    public void attachTrace(java.util.UUID id) { if (id!=null) traceId=id.toString(); }

    @ElementCollection
    @CollectionTable(name = "bug_progress", joinColumns = @JoinColumn(name = "report_id"))
    @OrderColumn(name = "step_no")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private java.util.List<BugProgress> history = new java.util.ArrayList<>();

    public BugReport(Member reporter, String title, String screen, String description) {
        this.reporter = reporter;
        this.title = title.strip();
        this.screen = screen == null || screen.isBlank() ? null : screen.strip();
        this.description = description.strip();
    }
}

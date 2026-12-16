package spring.study.report.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Embeddable
@NoArgsConstructor
@Getter
public class BugProgress {
    public enum State {
        RECEIVED("접수"), INVESTIGATING("재현 중"), FIXED("수정 완료"), DUPLICATE("중복");
        public final String label;
        State(String label) { this.label = label; }
        public String getLabel() { return label; }
    }

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(length = 20, nullable = false)
    private State state;
    private Long operatorId;
    private LocalDateTime changedAt;
    @Column(length = 64)
    private String buildId;
    private Long incidentId;
    @Column(length = 500)
    private String note;

    public BugProgress(State state, Long operatorId, String buildId, Long incidentId, String note) {
        if (state == null || buildId.length() > 64 || note.length() > 500 || (incidentId != null && incidentId < 1))
            throw new IllegalArgumentException("버그 처리 내용을 확인해 주세요");
        this.state = state;
        this.operatorId = operatorId;
        this.buildId = buildId.strip();
        this.incidentId = incidentId;
        this.note = note.strip();
        changedAt = LocalDateTime.now();
    }
}

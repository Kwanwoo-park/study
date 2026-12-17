package spring.study.studio.ops;

import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Getter
@Table(name = "trace_step", indexes = {
        @Index(name = "idx_trace_recent", columnList = "started_at"),
        @Index(name = "idx_trace_id", columnList = "trace_id,started_at")
})
public class TraceStep {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "trace_id", length = 36, nullable = false) private String traceId;
    @Column(name = "started_at", nullable = false) private long startedAt;
    @Column(length = 32, nullable = false) private String stage;
    @Column(length = 24, nullable = false) private String result;
    @Column(name = "elapsed_ms", nullable = false) private long elapsedMs;
}

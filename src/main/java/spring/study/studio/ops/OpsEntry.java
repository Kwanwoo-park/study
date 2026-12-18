package spring.study.studio.ops;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import spring.study.common.time.ServiceTime;

@Entity
@Table(name="studio_ops",indexes=@Index(columnList="kind,logged_at"))
public class OpsEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(length=16) String kind;
    @Column(length=240) String label;
    @Column(name="logged_at") LocalDateTime loggedAt;
    long amount;
    long errors;
    long latency;
    Long actor;
    Long peakHeap;

    protected OpsEntry() {}
    OpsEntry(String kind,String label,long amount) {
        this.kind=kind;
        this.label=label;
        this.amount=amount;
        loggedAt=ServiceTime.now();
    }
}

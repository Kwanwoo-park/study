package spring.study.activity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "activity_event", indexes = {
        @Index(name = "idx_activity_time", columnList = "occurred_at,kind"),
        @Index(name = "idx_activity_kind", columnList = "kind,occurred_at"),
        @Index(name = "idx_activity_actor", columnList = "actor,occurred_at"),
        @Index(name = "idx_activity_subject", columnList = "subject,kind,occurred_at")
})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class ActivityRow {
    @Id @Column(name = "event_id", length = 36) String eventId;
    @Column(nullable = false, length = 24) String kind;
    @Column(name = "occurred_at", nullable = false) long occurredAt;
    @Column(nullable = false) long actor;
    @Column(nullable = false, length = 100) String subject;
    Long related;
    @Column(name = "source_offset", nullable = false) long sourceOffset;

    ActivityRow(Activity event, long offset) {
        eventId = event.eventId();
        kind = event.kind().name();
        occurredAt = event.occurredAt();
        actor = event.actor();
        subject = event.subject();
        related = event.related();
        sourceOffset = offset;
    }
}

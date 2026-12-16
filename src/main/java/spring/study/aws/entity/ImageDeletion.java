package spring.study.aws.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;

@Entity
@Table(name = "image_deletion", indexes = @Index(name = "idx_image_deletion_due", columnList = "due_at,id"))
@Getter
@NoArgsConstructor
public class ImageDeletion {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 2048, nullable = false)
    private String location;
    @Column(name = "due_at", nullable = false)
    private Instant dueAt;
    private int attempts;

    public ImageDeletion(String location) {
        this.location = location;
        dueAt = Instant.now();
    }

    public void retry() {
        attempts++;
        dueAt = Instant.now().plusSeconds(Math.min(3600, 10L << Math.min(9, attempts)));
    }
}

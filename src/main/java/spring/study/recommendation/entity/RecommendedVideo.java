package spring.study.recommendation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "recommended_video")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecommendedVideo {
    public static final int URL_LIMIT = 2048;
    public static final int TITLE_LIMIT = 120;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, length = URL_LIMIT)
    private String url;

    @Column(length = TITLE_LIMIT)
    private String title;

    @Column(length = URL_LIMIT)
    private String thumbnail;

    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    @Column(length = 30)
    private String category;

    // Only the atomic view counter query writes this column after insertion.
    @Column(name = "view_count", nullable = false, updatable = false, columnDefinition = "BIGINT DEFAULT 0")
    private long viewCount;

    public RecommendedVideo(String url, String title, String thumbnail, Integer durationSeconds, String category) {
        update(url, title, thumbnail, durationSeconds, category);
    }

    public void update(String url, String title, String thumbnail, Integer durationSeconds, String category) {
        this.url = url;
        this.title = title;
        this.thumbnail = thumbnail;
        this.durationSeconds = durationSeconds;
        this.category = category;
    }
}

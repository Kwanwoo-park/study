package spring.study.recommendation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
    public static final int SLOT = 1;
    public static final int URL_LIMIT = 2048;

    @Id
    private Integer id = SLOT;

    @Column(nullable = false, length = URL_LIMIT)
    private String url;

    public RecommendedVideo(String url) {
        this.url = url;
    }
}

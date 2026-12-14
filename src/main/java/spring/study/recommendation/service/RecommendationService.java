package spring.study.recommendation.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.repository.RecommendedVideoRepository;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private final RecommendedVideoRepository videos;

    @Transactional(readOnly = true)
    public Optional<VideoLink> current() {
        return videos.findById(RecommendedVideo.SLOT)
                .flatMap(video -> VideoLink.parse(video.getUrl()));
    }

    @Transactional
    public void replace(VideoLink video) {
        videos.save(new RecommendedVideo(video.url()));
    }

    @Transactional
    public void clear() {
        videos.deleteById(RecommendedVideo.SLOT);
    }
}

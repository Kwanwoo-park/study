package spring.study.recommendation.repository;

import org.springframework.data.repository.Repository;
import spring.study.recommendation.entity.RecommendedVideo;

import java.util.Optional;

public interface RecommendedVideoRepository extends Repository<RecommendedVideo, Integer> {
    Optional<RecommendedVideo> findById(Integer id);
    RecommendedVideo save(RecommendedVideo video);
    void deleteById(Integer id);
}

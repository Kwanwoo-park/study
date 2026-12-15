package spring.study.recommendation.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import spring.study.recommendation.entity.RecommendedVideo;

import java.util.List;
import java.util.Optional;

public interface RecommendedVideoRepository extends Repository<RecommendedVideo, Integer> {
    Page<RecommendedVideo> findAllByOrderByIdDesc(Pageable pageable);
    Optional<RecommendedVideo> findById(Integer id);
    List<RecommendedVideo> findByUrl(String url);
    RecommendedVideo save(RecommendedVideo video);
    void delete(RecommendedVideo video);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RecommendedVideo v set v.viewCount = v.viewCount + 1 where v.id = :id")
    int incrementViews(int id);

    @Query("select v.viewCount from RecommendedVideo v where v.id = :id")
    Optional<Long> views(int id);
}

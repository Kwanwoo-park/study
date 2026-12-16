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
    @Query("select s.video from SavedVideo s where s.member.id = ?1 order by s.id desc")
    Page<RecommendedVideo> saved(Long memberId, Pageable pageable);

    @Query("select s.video from SavedVideo s where s.member.id = ?1 and s.video.id = ?2")
    Optional<RecommendedVideo> findSaved(long memberId, int videoId);

    @Query("select s.video.id from SavedVideo s where s.member.id = ?1 and s.video.id in ?2")
    List<Integer> savedIds(Long memberId, List<Integer> ids);

    @Modifying
    @Query("delete from SavedVideo s where s.member.id = ?1 and s.video.id = ?2")
    void forget(Long memberId, int id);

    @Modifying
    @Query("insert into SavedVideo (member, video) select m, v from member m, RecommendedVideo v where m.id = ?1 and v.id = ?2")
    int remember(Long memberId, int id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<RecommendedVideo> findForUpdateById(Integer id);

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

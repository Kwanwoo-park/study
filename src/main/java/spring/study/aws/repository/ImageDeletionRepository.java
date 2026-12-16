package spring.study.aws.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import spring.study.aws.entity.ImageDeletion;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public interface ImageDeletionRepository extends JpaRepository<ImageDeletion, Long> {
    List<ImageDeletion> findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(Instant now);

    @Query("""
            select (exists (select m.id from member m where m.profile in :locations)
                 or exists (select b.id from BoardImg b where b.imgSrc in :locations)
                 or exists (select d.id from diary_image d where d.imageUrl in :locations)
                 or exists (select c.id from collection c where c.imgSrc in :locations)
                 or exists (select i.id from ChatMessageImg i where i.imgSrc in :locations))
        """)
    boolean inUse(@Param("locations") Set<String> locations);
}

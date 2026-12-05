package spring.study.forbidden.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;

import java.util.List;

@Repository
public interface ForbiddenRepository extends JpaRepository<Forbidden, Long> {
    @Transactional
    @Modifying
    @Query("update forbidden set status = :status where id in (:idList)")
    int updateStatusInIdList(@Param("status") Status status, @Param("idList") List<Long> idList);

    @Transactional(readOnly = true)
    @Query("""
            select f from forbidden f
            where lower(f.word) like :#{#patterns.original()} escape '!'
               or lower(f.word) like :#{#patterns.english()} escape '!'
               or lower(f.word) like :#{#patterns.korean()} escape '!'
            """)
    List<Forbidden> searchByWord(@Param("patterns") LikePatterns patterns);

    @Transactional(readOnly = true)
    List<Forbidden> findByStatus(Status status);

    @Transactional(readOnly = true)
    List<Forbidden> findByStatusNot(Status status);

    @Transactional(readOnly = true)
    List<Forbidden> findByRisk(Risk risk);

    @Transactional(readOnly = true)
    Boolean existsByWord(String word);
}

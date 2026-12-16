package spring.study.memo.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.memo.dto.MemoSummaryDto;
import spring.study.memo.entity.Memo;
import spring.study.member.entity.Member;

import java.util.Optional;
import java.time.LocalDateTime;
import spring.study.memo.entity.MemoColor;

public interface MemoRepository extends JpaRepository<Memo, Long> {
    @Modifying
    @Query("""
        insert into MemoRevision (memo, title, content, savedAt)
        select m, m.title, m.content, m.updateTime from Memo m
        where m.id = :id and m.owner.id = :owner and m.version = :version
          and (m.title <> :title or m.content <> :content)
          and (m.content <> '' or m.title <> '제목 없는 메모')
        """)
    void snapshot(@Param("id") Long id, @Param("owner") long owner, @Param("version") long version,
                  @Param("title") String title, @Param("content") String content);

    @Query("select r.id from MemoRevision r where r.memo.id = ?1 order by r.id desc")
    java.util.List<Long> revisionIds(Long id, Pageable page);

    @Modifying
    @Query("delete from MemoRevision r where r.memo.id = ?1 and r.id < ?2")
    void prune(Long id, Long keepFrom);

    @Query("""
        select new spring.study.memo.dto.MemoSnapshot(r.title, r.content, r.savedAt)
        from MemoRevision r where r.memo.id = ?1 and r.memo.owner = ?2 order by r.id desc
        """)
    java.util.List<spring.study.memo.dto.MemoSnapshot> history(Long id, Member owner, Pageable page);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Memo m set m.title = :title, m.content = :content, m.color = :color, m.pinned = :pinned, " +
            "m.version = :version, m.updateTime = :updatedAt where m.id = :id and m.owner.id = :ownerId and m.version = :previousVersion")
    int persistDraft(@Param("id") Long id, @Param("ownerId") Long ownerId, @Param("previousVersion") long previousVersion,
                     @Param("version") long version, @Param("title") String title, @Param("content") String content,
                     @Param("color") MemoColor color, @Param("pinned") boolean pinned, @Param("updatedAt") LocalDateTime updatedAt);

    // Search both fields without loading full memo bodies into the list response.
    @Query("select new spring.study.memo.dto.MemoSummaryDto(m.id, m.title, substring(m.content, 1, 160), " +
            "m.color, m.pinned, m.version, m.registerTime, m.updateTime) from Memo m " +
            "where m.owner = :owner and (:pinnedOnly = false or m.pinned = true) " +
            "and (:color is null or m.color = :color) " +
            "and (:query = '' " +
            "or lower(m.title) like :#{#patterns.original()} escape '!' " +
            "or lower(m.title) like :#{#patterns.english()} escape '!' " +
            "or lower(m.title) like :#{#patterns.korean()} escape '!' " +
            "or lower(m.content) like :#{#patterns.original()} escape '!' " +
            "or lower(m.content) like :#{#patterns.english()} escape '!' " +
            "or lower(m.content) like :#{#patterns.korean()} escape '!')")
    @Transactional(readOnly = true)
    Page<MemoSummaryDto> search(@Param("owner") Member owner, @Param("query") String query,
                                    @Param("patterns") LikePatterns patterns, @Param("pinnedOnly") boolean pinnedOnly,
                                    @Param("color") MemoColor color,
                                    Pageable pageable);

    @Transactional(readOnly = true)
    Optional<Memo> findByIdAndOwner(Long id, Member owner);

    @Transactional(readOnly = true)
    Optional<Memo> findByCreationKeyAndOwner(String creationKey, Member owner);

    @Transactional(readOnly = true)
    long countByOwner(Member owner);

    @Transactional(readOnly = true)
    long countByOwnerAndPinnedTrue(Member owner);

    @Modifying
    @Query("""
            insert into MemoDraftCleanup (id, ownerId, dueAt)
            select m.id, m.owner.id, :now from Memo m where m.owner = :owner
            """)
    void queueDraftCleanup(@Param("owner") Member owner, @Param("now") java.time.Instant now);

    @Modifying
    @Query("delete from Memo m where m.owner = :owner")
    void deleteByOwner(@Param("owner") Member owner);

    void deleteByIdAndOwner_Id(Long id, Long ownerId);
}

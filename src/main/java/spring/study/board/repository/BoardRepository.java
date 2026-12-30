package spring.study.board.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.dto.BoardSearchHit;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface BoardRepository extends JpaRepository<Board, Long> {
    @Query(value = "select * from board where board_id=:id and publication='LIVE' for update", nativeQuery = true)
    Optional<Board> lockPublished(Long id);

    @Query(value = "select * from board where board_id=:id and member_id=:owner and publication<>'LIVE'", nativeQuery = true)
    Optional<Board> archivedForOwner(Long id, Long owner);

    @Query(value="select * from board where member_id=:owner", nativeQuery=true)
    List<Board> includingArchived(Long owner);

    @Query(value="select board_id from board where member_id=:owner and publish_id=:key", nativeQuery=true)
    Optional<Long> anyPublishId(Long owner, String key);

    Optional<Board> findByMemberAndPublishId(Member member, String publishId);

    // Comment and reaction pages check access without loading the post's photos.
    @EntityGraph(attributePaths = "member")
    Optional<Board> findForDiscussionById(Long id);

    String VISIBLE_TO_VIEWER = """
             where (b.visibility = PUBLIC or b.member = :viewer
                 or exists (select f.id from follow f where f.follower = :viewer and f.following = b.member))
            """;
    String VISIBLE_POSTS = VISIBLE_TO_VIEWER + """
               and (:savedOnly = false or exists (select bm.id from BoardBookmark bm where bm.board = b and bm.member = :viewer))
               and
            """;
    String UNLOCKED = """
            (b.price = 0 or b.member = :viewer or exists
                (select p.transactionId from BoardPurchase p where p.board = b and p.buyer = :viewer))
            """;
    String PREVIEW_MATCH = """
            (lower(b.preview) like :#{#patterns.original} escape '!'
             or lower(b.preview) like :#{#patterns.english} escape '!'
             or lower(b.preview) like :#{#patterns.korean} escape '!')
            """;
    String BODY_MATCH = """
            (lower(b.content) like :#{#patterns.original} escape '!'
             or lower(b.content) like :#{#patterns.english} escape '!'
             or lower(b.content) like :#{#patterns.korean} escape '!')
            """;
    String NAME_MATCH = """
            (lower(writer.name) like :#{#patterns.original} escape '!'
             or lower(writer.name) like :#{#patterns.english} escape '!'
             or lower(writer.name) like :#{#patterns.korean} escape '!')
            """;
    String COMMENT_MATCH = """
            (lower(c.comments) like :#{#patterns.original} escape '!'
             or lower(c.comments) like :#{#patterns.english} escape '!'
             or lower(c.comments) like :#{#patterns.korean} escape '!')
            """;
    String REPLY_MATCH = """
            (lower(r.reply) like :#{#patterns.original} escape '!'
             or lower(r.reply) like :#{#patterns.english} escape '!'
             or lower(r.reply) like :#{#patterns.korean} escape '!')
            """;
    String POST_ORDER = " order by b.registerTime desc, b.id desc";
    String POST_HIT = "select new spring.study.board.dto.BoardSearchHit(b.id, writer.name, case when " + UNLOCKED
            + " then b.content else concat('[유료] ', b.preview) end) from board b join b.member writer";

    @Query("select count(b) > 0 from board b" + VISIBLE_TO_VIEWER + " and b.id = :boardId")
    boolean isVisible(Long boardId, Member viewer);

    @Query("""
            select new spring.study.board.dto.BoardBookmarkDto(b.id, b.member.name,
                case when b.price > 0 then concat('[유료] ', b.preview) else substring(b.content, 1, 120) end, image.id, image.imgSrc)
            from board b left join b.img image on b.price = 0 and image.id = (select min(i.id) from BoardImg i where i.board = b)
            """ + VISIBLE_TO_VIEWER + " and b.id in :ids")
    List<BoardBookmarkDto> sharedPreviews(List<Long> ids, Member viewer);

    @Query("select b from board b join b.member writer" + VISIBLE_POSTS + "(" + PREVIEW_MATCH + " or " + NAME_MATCH
            + " or (" + UNLOCKED + " and (" + BODY_MATCH
            + " or exists (select c.id from comment c where c.board = b and " + COMMENT_MATCH + ")"
            + " or exists (select r.id from reply r where r.comment.board = b and " + REPLY_MATCH + "))))" + POST_ORDER)
    @EntityGraph(attributePaths = "member")
    Slice<Board> search(Member viewer, boolean savedOnly, LikePatterns patterns, Pageable pageable);

    @Query(POST_HIT + VISIBLE_POSTS + "(" + PREVIEW_MATCH + " or (" + UNLOCKED + " and " + BODY_MATCH + "))" + POST_ORDER)
    Slice<BoardSearchHit> searchContent(Member viewer, boolean savedOnly, LikePatterns patterns, Pageable pageable);

    @Query(POST_HIT + VISIBLE_POSTS + NAME_MATCH + POST_ORDER)
    Slice<BoardSearchHit> searchAuthors(Member viewer, boolean savedOnly, LikePatterns patterns, Pageable pageable);

    @Query("select new spring.study.board.dto.BoardSearchHit(b.id, writer.name, c.comments)"
            + " from comment c join c.board b left join c.member writer" + VISIBLE_POSTS + UNLOCKED + " and " + COMMENT_MATCH
            + " order by c.registerTime desc, c.id desc")
    Slice<BoardSearchHit> searchComments(Member viewer, boolean savedOnly, LikePatterns patterns, Pageable pageable);

    @Query("select new spring.study.board.dto.BoardSearchHit(b.id, writer.name, r.reply)"
            + " from reply r join r.comment c join c.board b left join r.member writer" + VISIBLE_POSTS + UNLOCKED + " and " + REPLY_MATCH
            + " order by r.registerTime desc, r.id desc")
    Slice<BoardSearchHit> searchReplies(Member viewer, boolean savedOnly, LikePatterns patterns, Pageable pageable);

    String HOME_FEED = """
            from board b where (b.member = :viewer or exists
              (select f.id from follow f where f.follower = :viewer and f.following = b.member))
            and not exists (select m.id from MemberMark m where m.owner=:viewer and m.kind=MUTE and m.target=cast(b.member.id as string))
            """;
    String BEFORE = """
            and (:time is null or b.registerTime < :time or (b.registerTime = :time and b.id < :id))
            order by b.registerTime desc, b.id desc
            """;

    @Query("select b " + HOME_FEED + BEFORE)
    @EntityGraph(attributePaths = "member")
    Slice<Board> homeFeed(Member viewer, LocalDateTime time, Long id, Pageable pageable);

    @Query("select count(b) " + HOME_FEED)
    long countHomeFeed(Member viewer);

    String AUTHOR_POSTS = "from board b where b.member = :author and (:includePrivate = true or b.visibility = PUBLIC) ";

    @Query("select b " + AUTHOR_POSTS + BEFORE)
    @EntityGraph(attributePaths = "member")
    Slice<Board> profileFeed(Member author, boolean includePrivate, LocalDateTime time, Long id, Pageable pageable);

    @Transactional(readOnly = true)
    List<Board> findByMember(Member member, Sort sort);

    @Transactional(readOnly = true)
    List<Board> findByMember(Member members);

    @Transactional(readOnly = true)
    Page<Board> findByRegisterTimeBetweenOrderByRegisterTimeDescIdDesc(LocalDateTime start, LocalDateTime end, Pageable pageable);

    @Transactional(readOnly = true)
    long countByMember(Member member);

    @Transactional(readOnly = true)
    long countByMemberAndVisibility(Member member, CommonVisibility visibility);


    @Transactional
    void deleteByMember(Member member);

    // The profile is ordered newest first. Only the IDs are needed for navigation.
    @Query("select min(b.id) " + AUTHOR_POSTS + "and b.id > :id")
    Optional<Long> previousId(Member author, boolean includePrivate, Long id);

    @Query("select max(b.id) " + AUTHOR_POSTS + "and b.id < :id")
    Optional<Long> nextId(Member author, boolean includePrivate, Long id);
}

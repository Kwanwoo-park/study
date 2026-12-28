package spring.study.favorite.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.favorite.dto.BoardFavoriteCount;
import spring.study.favorite.dto.FavoriteResponseDto;
import spring.study.favorite.entity.Favorite;
import spring.study.member.entity.Member;

import java.util.List;

@Repository
public interface FavoriteRepository extends JpaRepository<Favorite, Long> {
    @Query("""
            select new spring.study.favorite.dto.BoardFavoriteCount(
                f.board.id, f.emoji, count(f.id), sum(case when f.member = :viewer then 1 else 0 end))
            from favorite f where f.board.id in :boardIds group by f.board.id, f.emoji
            """)
    List<BoardFavoriteCount> summarize(@Param("viewer") Member viewer, @Param("boardIds") List<Long> boardIds);

    @Transactional(readOnly = true)
    Favorite findByMemberAndBoard(Member member, Board board);

    @Transactional(readOnly = true)
    @Query(value = """
            select new spring.study.favorite.dto.FavoriteResponseDto(
                f.id, f.emoji, f.board.id, m.id, m.email, m.name, m.profile, m.role, m.visibility)
            from favorite f join f.member m where f.board = :board order by f.id desc
            """, countQuery = "select count(f) from favorite f where f.board = :board")
    Page<FavoriteResponseDto> findFavoriteListByBoard(Board board, Pageable pageable);

    @Transactional(readOnly = true)
    List<Favorite> findByBoard(Board board);

    @Transactional(readOnly = true)
    List<Favorite> findByMember(Member member);

    @Transactional(readOnly = true)
    long countByBoard(Board board);

    @Transactional
    void deleteByMember(Member member);

    @Transactional
    void deleteByBoard(Board board);

    @Transactional(readOnly = true)
    Boolean existsByMemberAndBoard(Member member, Board board);

}

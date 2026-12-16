package spring.study.favorite.service;

import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import spring.study.board.entity.Board;
import spring.study.favorite.entity.Favorite;
import spring.study.member.entity.Member;
import spring.study.favorite.repository.FavoriteRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Service
public class FavoriteService {
    private final FavoriteRepository favoriteRepository;

    @Transactional
    public Favorite save(Member member, Board board) {
        Favorite favorite = Favorite.builder()
                .board(board)
                .member(member)
                .build();

        return favoriteRepository.save(favorite);
    }

    @Transactional(readOnly = true)
    public List<Favorite> findByBoard(Board board) {
        return favoriteRepository.findByBoard(board);
    }

    @Transactional(readOnly = true)
    public List<Favorite> findByMember(Member member) {
        return favoriteRepository.findByMember(member);
    }

    @Transactional(readOnly = true)
    public Favorite findByMemberAndBoard(Member member, Board board) {
        return favoriteRepository.findByMemberAndBoard(member, board);
    }

    @Transactional(readOnly = true)
    public Boolean existFavorite(Member member, Board board) {
        return favoriteRepository.existsByMemberAndBoard(member, board);
    }

    @Transactional(readOnly = true)
    public List<Favorite> getFavorites(Board board, int cursor, int limit) {
        return favoriteRepository.findByBoard(
                board,
                PageRequest.of(cursor, limit, Sort.by("id").descending())
        );
    }

    @Transactional(readOnly = true)
    public long countFavorites(Board board) {
        return favoriteRepository.countByBoard(board);
    }

    public record Summary(Map<Long, Boolean> liked, Map<Long, Long> counts) {}

    @Transactional(readOnly = true)
    public Summary summarize(Member viewer, List<Long> boardIds) {
        if (boardIds.isEmpty()) return new Summary(Map.of(), Map.of());
        Map<Long, Boolean> liked = new HashMap<>();
        Map<Long, Long> counts = new HashMap<>();
        for (long id : boardIds) {
            liked.put(id, false);
            counts.put(id, 0L);
        }
        for (var row : favoriteRepository.summarize(viewer, boardIds)) {
            liked.put(row.boardId(), row.viewerMatches() > 0);
            counts.put(row.boardId(), row.total());
        }
        return new Summary(liked, counts);
    }

    @Transactional
    public void deleteById(Favorite favorite) {
        favoriteRepository.deleteById(favorite.getId());
    }

    @Transactional
    public void deleteByMember(Member member) {
        favoriteRepository.deleteByMember(member);
    }

    @Transactional
    public void deleteByBoard(Board board) {
        favoriteRepository.deleteByBoard(board);
    }
}

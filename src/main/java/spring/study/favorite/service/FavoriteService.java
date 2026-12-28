package spring.study.favorite.service;

import org.springframework.context.ApplicationEventPublisher;
import spring.study.activity.Activity;
import spring.study.activity.Activity.Kind;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.common.dto.Reactions;
import spring.study.favorite.dto.BoardFavoriteCount;
import spring.study.favorite.dto.FavoriteResponseDto;
import spring.study.favorite.entity.Favorite;
import spring.study.favorite.repository.FavoriteRepository;
import spring.study.member.entity.Member;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Service
public class FavoriteService {
    private final FavoriteRepository favoriteRepository;
    private final ApplicationEventPublisher activityEvents;

    @Transactional
    public Favorite save(Member member, Board board) {
        return save(member, board, Reactions.LIKE);
    }

    @Transactional
    public Favorite save(Member member, Board board, String emoji) {
        Favorite favorite = Favorite.builder()
                .emoji(emoji)
                .board(board)
                .member(member)
                .build();

        Favorite saved = favoriteRepository.save(favorite);
        activityEvents.publishEvent(Activity.of(Kind.LIKE, member.getId(), board.getId(), null));
        return saved;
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
    public Page<FavoriteResponseDto> getFavorites(Board board, int cursor, int limit) {
        return favoriteRepository.findFavoriteListByBoard(board, PageRequest.of(cursor, limit));
    }

    @Transactional(readOnly = true)
    public long countFavorites(Board board) {
        return favoriteRepository.countByBoard(board);
    }

    public record Summary(Map<Long, Boolean> liked, Map<Long, Long> counts, Map<Long, String> mine) {}

    @Transactional(readOnly = true)
    public Summary summarize(Member viewer, List<Long> boardIds) {
        Map<Long, Boolean> liked = new HashMap<>();
        Map<Long, Long> totals = new HashMap<>();
        Map<Long, String> mine = new HashMap<>();
        for (long id : boardIds) {
            liked.put(id, false);
            totals.put(id, 0L);
        }
        if (!boardIds.isEmpty()) {
            for (BoardFavoriteCount row : favoriteRepository.summarize(viewer, boardIds)) {
                totals.merge(row.boardId(), row.total(), Long::sum);
                if (row.viewerMatches() > 0) {
                    liked.put(row.boardId(), true);
                    mine.put(row.boardId(), row.emoji());
                }
            }
        }
        return new Summary(liked, totals, mine);
    }

    @Transactional(readOnly = true)
    public Reactions reactions(Member viewer, long boardId) {
        Map<String, Long> counts = new HashMap<>();
        String mine = null;
        for (BoardFavoriteCount row : favoriteRepository.summarize(viewer, List.of(boardId))) {
            counts.put(row.emoji(), row.total());
            if (row.viewerMatches() > 0) mine = row.emoji();
        }
        return new Reactions(counts, mine);
    }

    @Transactional
    public void deleteById(Favorite favorite) {
        favoriteRepository.deleteById(favorite.getId());
        activityEvents.publishEvent(Activity.of(Kind.UNLIKE, favorite.getMember().getId(), favorite.getBoard().getId(), null));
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

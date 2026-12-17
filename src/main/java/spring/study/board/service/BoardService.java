package spring.study.board.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import spring.study.studio.social.Mention;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.dto.BoardCursor;
import spring.study.board.dto.BoardFeedPage;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.entity.Board;
import spring.study.board.repository.BoardRepository;
import spring.study.common.dto.PageView;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.common.search.KeyboardSearch;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@RequiredArgsConstructor
@Service
public class BoardService {
    private final BoardRepository boardRepository;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public boolean isVisible(Long boardId, Member viewer) {
        return boardRepository.isVisible(boardId, viewer);
    }

    @Transactional(readOnly = true)
    public List<BoardBookmarkDto> sharedPreviews(List<Long> ids, Member viewer) {
        return boardRepository.sharedPreviews(ids, viewer);
    }

    @Transactional
    public Board save(BoardRequestDto dto) {
        var saved = boardRepository.save(dto.toEntity());
        if ("LIVE".equals(saved.getPublication())) events.publishEvent(Mention.post(saved));
        return saved;
    }

    @Transactional
    public Board save(Board board) {
        return boardRepository.save(board);
    }

    @Transactional(readOnly = true)
    public Long publishedId(Member member, String publishId) {
        if (publishId == null) return null;
        return boardRepository.anyPublishId(member.getId(),publishId).orElse(null);
    }

    @Transactional(readOnly = true)
    public Slice<Board> search(Member viewer, String keyword, boolean savedOnly, int page, int limit) {
        return boardRepository.search(viewer, savedOnly,
                KeyboardSearch.containsPatterns(keyword), PageRequest.of(page, limit));
    }

    @Transactional(readOnly = true)
    public List<BoardSearchCard> searchCards(Member viewer, String keyword, boolean savedOnly, BoardSearchGroup selected, int page) {
        var patterns = KeyboardSearch.containsPatterns(keyword);
        var pageable = PageRequest.of(page, 10);
        List<BoardSearchCard> cards = new ArrayList<>();
        for (BoardSearchGroup group : BoardSearchGroup.values()) {
            if (selected != null && selected != group) continue;
            if (keyword.isEmpty() && group != BoardSearchGroup.CONTENT) continue;
            Slice<BoardSearchHit> hits = switch (group) {
                case CONTENT -> boardRepository.searchContent(viewer, savedOnly, patterns, pageable);
                case AUTHOR -> boardRepository.searchAuthors(viewer, savedOnly, patterns, pageable);
                case COMMENT -> boardRepository.searchComments(viewer, savedOnly, patterns, pageable);
                case REPLY -> boardRepository.searchReplies(viewer, savedOnly, patterns, pageable);
            };
            if (hits.hasContent()) cards.add(new BoardSearchCard(group, hits));
        }
        return cards;
    }

    @Transactional(readOnly = true)
    public Page<Board> findNewBoard(LocalDateTime start, LocalDateTime end, Pageable pageable) {
        return boardRepository.findByRegisterTimeBetweenOrderByRegisterTimeDescIdDesc(start, end, pageable);
    }

    @Transactional(readOnly = true)
    public BoardFeedPage homeFeed(Member viewer, BoardCursor cursor) {
        var slice = boardRepository.homeFeed(viewer, cursor.time(), cursor.id(), cursor.pageable());
        return BoardFeedPage.from(slice, cursor, () -> boardRepository.countHomeFeed(viewer));
    }

    @Transactional(readOnly = true)
    public BoardFeedPage profileFeed(Member author, boolean includePrivate, BoardCursor cursor) {
        var slice = boardRepository.profileFeed(author, includePrivate, cursor.time(), cursor.id(), cursor.pageable());
        return BoardFeedPage.from(slice, cursor, () -> countByMember(author, includePrivate));
    }

    @Transactional(readOnly = true)
    public PageView<BoardResponseDto> findAll(Integer page, Integer size) {
        Page<Board> list = boardRepository.findAll(PageRequest.of(page, size, Sort.by("id").descending()));
        return PageView.of(list.map(BoardResponseDto::new));
    }

    @Transactional(readOnly = true)
    public List<Board> findByMember(Member member) {
        return boardRepository.findByMember(member, Sort.by("id").descending());
    }

    @Transactional(readOnly = true)
    public List<Board> findAll() {
        return boardRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Board findById(Long id) {
        return boardRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 게시글입니다"));
    }

    @Transactional(readOnly = true)
    public Boolean existBoard(Long id) {
        return boardRepository.existsById(id);
    }

    @Transactional(readOnly = true)
    public Long countByMember(Member member) {
        return boardRepository.countByMember(member);
    }

    @Transactional(readOnly = true)
    public long countByMember(Member member, boolean includePrivate) {
        if (includePrivate) {
            return boardRepository.countByMember(member);
        }

        return boardRepository.countByMemberAndVisibility(member, CommonVisibility.PUBLIC);
    }

    @Transactional(readOnly = true)
    public long[] getBoardIdList(Long id, Member member) {
        return getBoardIdList(id, member, true);
    }

    @Transactional(readOnly = true)
    public long[] getBoardIdList(Long id, Member member, boolean includePrivate) {
        Board previous = includePrivate
                ? boardRepository.findFirstByMemberAndIdGreaterThanOrderByIdAsc(member, id).orElse(null)
                : boardRepository.findFirstByMemberAndVisibilityAndIdGreaterThanOrderByIdAsc(
                        member, CommonVisibility.PUBLIC, id).orElse(null);
        Board next = includePrivate
                ? boardRepository.findFirstByMemberAndIdLessThanOrderByIdDesc(member, id).orElse(null)
                : boardRepository.findFirstByMemberAndVisibilityAndIdLessThanOrderByIdDesc(
                        member, CommonVisibility.PUBLIC, id).orElse(null);
        return new long[]{previous == null ? 0L : previous.getId(), next == null ? 0L : next.getId()};
    }

    @Transactional
    public long updateBoard(Long id, String content, CommonVisibility visibility) {
        Board board = boardRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException(
                "존재하지 않는 게시글입니다."
        ));

        board.changeContent(content);
        board.changeVisibility(visibility);

        return board.getId();
    }

    @Transactional
    public long updateBoard(Long id, String content) {
        return updateBoard(id, content, null);
    }

    @Transactional
    public void deletePermanently(Board board) {
        boardRepository.delete(board);
    }

    @Transactional
    public void deleteById(Long id) {
        boardRepository.deleteById(id);
    }

    public List<Board> allForCleanup(Member member) {
        return boardRepository.includingArchived(member.getId());
    }

    @Transactional
    public void deleteByMember(Member member) {
        boardRepository.deleteAll(allForCleanup(member));
    }
}

package spring.study.board.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.component.BoardPurchases;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.dto.BoardCursor;
import spring.study.board.dto.BoardFeedPage;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardResponseDto;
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
import spring.study.studio.social.Mention;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

@RequiredArgsConstructor
@Service
public class BoardService {
    public static final int SEARCH_PAGE_SIZE = 10;

    private final BoardRepository boardRepository;
    private final BoardPurchases purchases;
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
        Board saved = boardRepository.save(dto.toEntity());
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
    public BoardFeedPage searchFeed(Member viewer, String keyword, boolean savedOnly, int page, int limit) {
        Slice<Board> slice = search(viewer, keyword, savedOnly, page, limit);
        return BoardFeedPage.search(slice, projection(slice, viewer));
    }

    @Transactional(readOnly = true)
    public List<BoardSearchCard> searchCards(Member viewer, String keyword, boolean savedOnly, BoardSearchGroup selected, int page) {
        KeyboardSearch.LikePatterns patterns = KeyboardSearch.containsPatterns(keyword);
        PageRequest pageable = PageRequest.of(page, SEARCH_PAGE_SIZE);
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
        Slice<Board> slice = boardRepository.homeFeed(viewer, cursor.time(), cursor.id(), cursor.pageable());
        return BoardFeedPage.from(slice, cursor, () -> boardRepository.countHomeFeed(viewer), projection(slice, viewer));
    }

    @Transactional(readOnly = true)
    public BoardFeedPage profileFeed(Member author, Member viewer, boolean includePrivate, BoardCursor cursor) {
        Slice<Board> slice = boardRepository.profileFeed(author, includePrivate, cursor.time(), cursor.id(), cursor.pageable());
        return BoardFeedPage.from(slice, cursor, () -> countByMember(author, includePrivate), projection(slice, viewer));
    }

    private Function<Board, BoardResponseDto> projection(Slice<Board> slice, Member viewer) {
        Set<Long> owned = purchases.purchasedIds(viewer, slice.getContent());
        return board -> new BoardResponseDto(board, board.isPaid()
                && !board.getMember().getId().equals(viewer.getId()) && !owned.contains(board.getId()));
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
        return findOptional(id).orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 게시글입니다"));
    }

    @Transactional(readOnly = true)
    public Board findForDiscussion(Long id) {
        return boardRepository.findForDiscussionById(id)
                .orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 게시글입니다"));
    }

    @Transactional(readOnly = true)
    public Optional<Board> findOptional(Long id) {
        return boardRepository.findById(id);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Board lockPublished(Long id) {
        return boardRepository.lockPublished(id).orElseThrow(() -> new ResourceNotFoundException("판매 중인 게시글이 없습니다."));
    }

    @Transactional(readOnly = true)
    public Board forPhoto(Long id, Member viewer) {
        return boardRepository.findById(id).or(() -> boardRepository.archivedForOwner(id, viewer.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("게시글 첨부 파일이 없습니다."));
    }

    @Transactional(readOnly = true)
    public long countByMember(Member member, boolean includePrivate) {
        if (includePrivate) {
            return boardRepository.countByMember(member);
        }

        return boardRepository.countByMemberAndVisibility(member, CommonVisibility.PUBLIC);
    }

    public record Neighbors(long previous, long next) {}

    @Transactional(readOnly = true)
    public Neighbors neighbors(Long id, Member member, boolean includePrivate) {
        return new Neighbors(
                boardRepository.previousId(member, includePrivate, id).orElse(0L),
                boardRepository.nextId(member, includePrivate, id).orElse(0L)
        );
    }

    @Transactional
    public long updateBoard(Long id, String content, CommonVisibility visibility) {
        Board board = boardRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException(
                "존재하지 않는 게시글입니다."
        ));

        board.changeContent(content);
        board.changeVisibility(visibility);
        indexChanged(board);

        return board.getId();
    }

    @Transactional
    public long updateBoard(Long id, String content) {
        return updateBoard(id, content, null);
    }

    @Transactional
    public void deletePermanently(Board board) {
        indexChanged(board);
        boardRepository.delete(board);
    }

    public void indexChanged(Board board) {
        events.publishEvent(spring.study.activity.Activity.of(spring.study.activity.Activity.Kind.EDIT,
                board.getMember().getId(), board.getId(), null));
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

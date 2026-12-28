package spring.study.comment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import spring.study.studio.social.Mention;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.comment.dto.CommentListResponseDto;
import spring.study.comment.dto.CommentResponseDto;
import spring.study.comment.entity.Comment;
import spring.study.comment.repository.CommentRepository;
import spring.study.common.dto.PageView;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.member.entity.Member;

import java.util.HashMap;
import java.util.Map;
import java.util.List;

@RequiredArgsConstructor
@Service
public class CommentService {
    private final CommentRepository commentRepository;
    private final ApplicationEventPublisher events;

    @Transactional
    public Comment save(Comment comment) {
        Comment saved = commentRepository.save(comment);
        events.publishEvent(new Mention(saved.getBoard(), saved.getMember(), saved.getComments(), saved.getId(), null));
        return saved;
    }

    @Transactional(readOnly = true)
    public PageView<CommentResponseDto> findAll(Integer page, Integer size) {
        Page<Comment> list = commentRepository.findAll(PageRequest.of(page, size, Sort.by("id").descending()));
        return PageView.of(list.map(CommentResponseDto::new));
    }

    @Transactional(readOnly = true)
    public Comment findById(Long id) {
        return commentRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 댓글입니다"));
    }

    @Transactional
    public Comment findById(Long id, Member member, Board board) {
        Comment comment = commentRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 댓글입니다"));

        member.removeComment(comment);
        board.removeComment(comment);

        return comment;
    }

    @Transactional(readOnly = true)
    public List<Comment> findAll() {
        return commentRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Comment findForDiscussion(Long id) {
        return commentRepository.findForDiscussionById(id)
                .orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 댓글입니다"));
    }

    @Transactional(readOnly = true)
    public Page<CommentListResponseDto> getComments(Board board, int cursor, int limit) {
        return commentRepository.findCommentListByBoard(board, PageRequest.of(cursor, limit));
    }

    @Transactional(readOnly = true)
    public Boolean existComment(Member member, Board board) {
        return commentRepository.existsByMemberAndBoard(member, board);
    }

    @Transactional(readOnly = true)
    public long countComments(Board board) {
        return commentRepository.countByBoard(board);
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> countByBoardIds(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, Long> counts = new HashMap<>();
        ids.forEach(id -> counts.put(id, 0L));
        commentRepository.countByBoardIds(ids).forEach(row -> counts.put(row[0], row[1]));
        return counts;
    }

    public void deleteComment(Board board) {
        commentRepository.deleteByBoard(board);
    }

    public void deleteByMember(Member member) {
        commentRepository.deleteByMember(member);
    }

    @Transactional
    public Long updateComments(Long id, String comments) {
        Comment comment = commentRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException(
                "존재하지 않는 댓글입니다."
        ));

        comment.changeComments(comments);

        return comment.getId();
    }

    public void deleteById(Long id) {
        commentRepository.findById(id).filter(c -> c.getMember() != null).ifPresent(c ->
                events.publishEvent(spring.study.activity.Activity.of(spring.study.activity.Activity.Kind.REMOVE_COMMENT,
                        c.getMember().getId(), c.getBoard().getId(), id)));
        commentRepository.deleteById(id);
    }
}

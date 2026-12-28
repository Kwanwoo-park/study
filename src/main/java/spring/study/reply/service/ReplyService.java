package spring.study.reply.service;

import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import spring.study.studio.social.Mention;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import spring.study.comment.dto.DiscussionAuthor;
import spring.study.reply.dto.ReplyRequestDto;
import spring.study.reply.dto.ReplyResponseDto;
import spring.study.comment.entity.Comment;
import spring.study.reply.entity.Reply;
import spring.study.member.entity.Member;
import spring.study.reply.repository.ReplyRepository;
import spring.study.common.exception.ResourceNotFoundException;

import java.util.List;

@RequiredArgsConstructor
@Service
public class ReplyService {
    private final ReplyRepository replyRepository;
    private final ApplicationEventPublisher events;

    @Transactional
    public Reply save(ReplyRequestDto dto, Member member, Comment comment) {
        dto.setMember(member);
        dto.setComment(comment);

        Reply saved = replyRepository.save(dto.toEntity());
        events.publishEvent(new Mention(comment.getBoard(), member, saved.getReply(), comment.getId(), saved.getId()));
        return saved;
    }

    @Transactional
    public Reply save(ReplyRequestDto replyRequestDto) {
        return replyRepository.save(replyRequestDto.toEntity());
    }

    @Transactional(readOnly = true)
    public Reply findById(Long id) {
        return replyRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 답글입니다"));
    }

    @Transactional(readOnly = true)
    public List<Reply> findReply(Comment comment) {
        return replyRepository.findByComment(comment);
    }

    @Transactional(readOnly = true)
    public Page<ReplyResponseDto> getReplies(Comment comment, int cursor, int limit) {
        DiscussionAuthor commentAuthor = DiscussionAuthor.from(comment.getMember());
        return replyRepository.findReplyListByComment(comment, PageRequest.of(cursor, limit))
                .map(row -> row.withCommentAuthor(commentAuthor));
    }

    public void deleteReply(Member member) {
        replyRepository.deleteByMember(member);
    }

    public void deleteByComments(List<Comment> list) {
        for (Comment comment : list) {
            replyRepository.deleteByComment(comment);
        }
    }

    public void deleteReply(Long id) {
        replyRepository.deleteById(id);
    }

    @Transactional
    public Long update(Long id, String content) {
        Reply reply = findById(id);
        reply.changeReply(content);
        return reply.getId();
    }
}

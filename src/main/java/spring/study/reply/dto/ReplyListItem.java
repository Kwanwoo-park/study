package spring.study.reply.dto;

import spring.study.comment.dto.DiscussionAuthor;

public record ReplyListItem(Long id, String reply, Long authorId, String email, String name, String profile) {
    public ReplyResponseDto withCommentAuthor(DiscussionAuthor commentAuthor) {
        return new ReplyResponseDto(id, reply, DiscussionAuthor.of(authorId, email, name, profile), commentAuthor);
    }
}

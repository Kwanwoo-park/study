package spring.study.comment.dto;

public record CommentListResponseDto(Long id, String comments, DiscussionAuthor member, int replyCount) {
    public CommentListResponseDto(Long id, String comments, Long authorId, String email, String name,
                                  String profile, int replyCount) {
        this(id, comments, DiscussionAuthor.of(authorId, email, name, profile), replyCount);
    }
}

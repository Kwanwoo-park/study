package spring.study.comment.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import spring.study.member.entity.Member;

@Getter
@AllArgsConstructor
public class CommentListResponseDto {
    private final Long id;
    private final String comments;
    private final Member member;
    private final int replyCount;
}

package spring.study.reply.dto;

import spring.study.comment.dto.DiscussionAuthor;

public record ReplyResponseDto(Long id, String reply, DiscussionAuthor member, DiscussionAuthor commentMember) {}

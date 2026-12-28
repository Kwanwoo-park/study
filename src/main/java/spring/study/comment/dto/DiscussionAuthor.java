package spring.study.comment.dto;

import spring.study.member.entity.Member;

/** The comment panel and mobile clients need only the profile link, display name and avatar. */
public record DiscussionAuthor(Long id, String email, String name, String profile) {
    public static DiscussionAuthor of(Long id, String email, String name, String profile) {
        return id == null ? null : new DiscussionAuthor(id, email, name, Member.normalizeProfile(profile));
    }

    public static DiscussionAuthor from(Member member) {
        return member == null ? null
                : new DiscussionAuthor(member.getId(), member.getEmail(), member.getName(), member.getProfile());
    }
}

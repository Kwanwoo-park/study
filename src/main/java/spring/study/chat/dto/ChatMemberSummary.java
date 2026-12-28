package spring.study.chat.dto;

import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

/** Public sender fields shared by history, room listings and live chat. */
public record ChatMemberSummary(Long id, String email, String name, Role role, String profile, CommonVisibility visibility) {
    public ChatMemberSummary {
        profile = Member.normalizeProfile(profile);
    }

    public static ChatMemberSummary from(Member member) {
        return member == null ? null : new ChatMemberSummary(member.getId(), member.getEmail(), member.getName(),
                member.getRole(), member.getProfile(), member.getVisibility());
    }
}

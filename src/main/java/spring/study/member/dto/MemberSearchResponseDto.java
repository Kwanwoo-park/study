package spring.study.member.dto;

import spring.study.member.entity.Member;

public record MemberSearchResponseDto(Long id, String name, String profile) {
    public MemberSearchResponseDto {
        profile = Member.normalizeProfile(profile);
    }
}

package spring.study.jwt.dto;

import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.dto.MobileCapabilities;
import java.util.List;

public record MobileMemberResponse(Long id, String email, String name, Role role, String profile, CommonVisibility visibility, List<String> features) {
    public MobileMemberResponse(Member member) {
        this(
                member.getId(),
                member.getEmail(),
                member.getName(),
                member.getRole(),
                member.getProfile(),
                member.getVisibility(),
                MobileCapabilities.CURRENT.features()
        );
    }
}

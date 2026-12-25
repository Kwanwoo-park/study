package spring.study.jwt.dto;

import spring.study.common.dto.IpLocationResponse;
import spring.study.common.component.PrivacyMask;
import spring.study.jwt.entity.RefreshToken;

import java.time.Instant;

public record AdminTokenSessionResponse(Long memberId, String memberEmail, String client, String ipAddress,
                                        IpLocationResponse ipLocation, Instant expiresAt) {
    public AdminTokenSessionResponse(RefreshToken token, String memberEmail, IpLocationResponse ipLocation) {
        this(
                token.getMemberId(),
                memberEmail == null ? "탈퇴한 회원" : PrivacyMask.email(memberEmail),
                token.getClient(),
                PrivacyMask.ip(token.getIpAddress()),
                ipLocation,
                token.getExpiresAt()
        );
    }
}

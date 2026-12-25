package spring.study.jwt.dto;

import spring.study.member.entity.Member;

import java.time.Instant;

public record TokenClaims(Long memberId, String email, String role, String type, String jti, Instant expiresAt,
                          String sessionId, Instant adminVerifiedAt) {
    public TokenClaims(Long memberId, String email, String role, String type, String jti, Instant expiresAt) {
        this(memberId, email, role, type, jti, expiresAt, null, null);
    }

    public boolean matchesActiveMember(Member member) {
        return !member.isAccessBlocked() && member.getEmail().equals(email) && member.getRole().getValue().equals(role);
    }
}

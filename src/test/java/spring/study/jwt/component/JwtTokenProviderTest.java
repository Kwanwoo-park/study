package spring.study.jwt.component;

import org.junit.jupiter.api.Test;
import spring.study.common.exception.JwtValidationException;
import spring.study.jwt.dto.IssuedToken;
import spring.study.jwt.dto.TokenClaims;
import spring.study.jwt.entity.TokenName;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenProviderTest {
    private final JwtTokenProvider tokenProvider = JwtFilterFixture.tokens();
    private final Member member = Member.builder().id(7L).email("jwt@test.com").role(Role.USER).build();

    @Test
    void onlyAdminSessionsWithARecordedEmailCheckCanAuthenticate() {
        Member admin = Member.builder().id(8L).email("admin@test.com").role(Role.ADMIN).build();
        String unverified = tokenProvider.createAccessToken(admin, "admin-session").value();
        assertThrows(JwtValidationException.class, () -> tokenProvider.parse(unverified, TokenName.ACCESS.getValue()));
        Instant verified = Instant.now().minusSeconds(1900).truncatedTo(ChronoUnit.SECONDS);
        IssuedToken refresh = tokenProvider.createRefreshToken(admin, "admin-session", verified);
        TokenClaims claims = tokenProvider.parse(refresh.value(), TokenName.REFRESH.getValue());
        assertEquals(verified, claims.adminVerifiedAt());
    }

    @Test
    void modifiedTokenShouldBeRejected() {
        String token = tokenProvider.createAccessToken(member).value();
        String[] parts = token.split("\\.");
        parts[1] = (parts[1].startsWith("a") ? "b" : "a") + parts[1].substring(1);
        String modified = String.join(".", parts);

        assertThrows(JwtValidationException.class, () -> tokenProvider.parse(modified, TokenName.ACCESS.getValue()));
    }

    @Test
    void refreshTokenCannotBeUsedAsAccessToken() {
        String token = tokenProvider.createRefreshToken(member).value();

        assertThrows(JwtValidationException.class, () -> tokenProvider.parse(token, TokenName.ACCESS.getValue()));
    }
}

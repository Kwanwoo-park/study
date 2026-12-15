package spring.study.jwt.dto;

import java.time.Instant;

public record AuthenticationTokens(String accessToken, String refreshToken,
                                   Instant accessTokenExpiresAt, Instant refreshTokenExpiresAt) {
    public static AuthenticationTokens of(IssuedToken access, IssuedToken refresh) {
        return new AuthenticationTokens(access.value(), refresh.value(), access.expiresAt(), refresh.expiresAt());
    }
}

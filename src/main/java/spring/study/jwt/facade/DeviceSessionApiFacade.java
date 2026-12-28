package spring.study.jwt.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.jwt.dto.DeviceSessionRevoked;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DeviceSessionApiFacade {
    private final RefreshTokenService tokens;
    private final MemberService members;
    private final ApplicationEventPublisher events;

    public ResponseEntity<?> list(Member member, String currentSession) {
        List<Session> result = tokens.sessions(member.getId()).stream().map(token -> new Session(
                token.getSessionId(), token.getClient(), token.getIpAddress(), token.getLastSeenAt(),
                Objects.equals(currentSession, token.getSessionId()))).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @Transactional
    public ResponseEntity<?> revoke(Member member, UUID sessionId) {
        members.findByIdForUpdate(member.getId()).orElseThrow();
        String id = sessionId.toString();
        if (!tokens.revokeSession(id, member.getId())) return ResponseEntity.notFound().build();
        events.publishEvent(new DeviceSessionRevoked(id));
        return ResponseEntity.noContent().build();
    }

    public record Session(String id, String client, String ipAddress, Instant lastSeenAt, boolean current) {}
}

package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.entity.CommonVisibility;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class RooftopAccess implements HandshakeInterceptor {
    static final String LOGIN = RooftopAccess.class.getName() + ".login";
    private final IpBlockClientAddress addresses;
    private final IpBlockService blocks;
    private final RefreshTokenService tokens;
    private final MemberService members;

    record Login(long memberId, String device, String ip) {}

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servlet)
                || !(request.getPrincipal() instanceof Authentication auth) || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof Member member) || member.isAccessBlocked()
                || !(servlet.getServletRequest().getAttribute(JwtAuthenticationFilter.SESSION_ID) instanceof String device)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        Login login = new Login(member.getId(), device, addresses.resolve(servlet.getServletRequest()));
        if (current(login) == null) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put(LOGIN, login);
        return true;
    }

    Member current(Login login) {
        if (login.ip() == null || !blocks.permits(login.ip()) || !tokens.isSessionValid(login.device(), login.memberId())) return null;
        Member member = members.findById(login.memberId());
        return member.isAccessBlocked() ? null : member;
    }

    public static String publicName(Member member) {
        String name = member.getName();
        if (member.getVisibility() == CommonVisibility.PRIVATE || name == null || name.isBlank() || name.contains("@")) {
            return "옥상 주민";
        }
        String trimmed = name.strip();
        int length = Math.min(AvatarNamePolicy.MAX_LENGTH, trimmed.codePointCount(0, trimmed.length()));
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, length));
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception failure) {}
}

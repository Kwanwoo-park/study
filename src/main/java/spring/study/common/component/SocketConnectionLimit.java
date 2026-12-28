package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import spring.study.common.exception.RateLimitExceeded;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class SocketConnectionLimit implements HandshakeInterceptor {
    private final RequestRateLimiter limits;
    private final IpBlockClientAddress addresses;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servlet)) return false;
        HttpServletRequest http = servlet.getServletRequest();
        String subject = HttpRatePolicy.identity(request.getPrincipal(), addresses.resolve(http)).subject();
        try {
            limits.check(RateLimit.WS_CONNECT, subject);
            return true;
        } catch (RateLimitExceeded exceeded) {
            exceeded.mark(http);
            response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            response.getHeaders().set(HttpHeaders.RETRY_AFTER, exceeded.retryAfter());
        } catch (DataAccessException unavailable) {
            response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
            response.getHeaders().set(HttpHeaders.RETRY_AFTER, "1");
        }
        response.getHeaders().setCacheControl("no-store");
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception failure) {}
}

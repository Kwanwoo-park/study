package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.HtmlUtils;
import spring.study.admin.service.IpBlockService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Component
@Order(IpBlockFilter.ORDER)
@RequiredArgsConstructor
public class IpBlockFilter extends OncePerRequestFilter {
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 25;
    public static final String BLOCKED = IpBlockFilter.class.getName() + ".blocked";
    private final IpBlockClientAddress clientAddress;
    private final IpBlockService blocks;
    private final ObjectMapper objectMapper;
    private final BlockedIpMessage blockedMessage;
    private final spring.study.admin.service.LoginMonitor monitor;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        IpBlockClientAddress.Origin origin = clientAddress.origin(request);
        request.setAttribute(ClientIpResolver.RESOLVED_ADDRESS, origin);
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/api/member/login") || path.equals("/api/mobile/auth/login"))
            monitor.record(origin.route().name(), "", "");
        if (origin.route() == IpBlockClientAddress.Route.DIRECT_DENIED) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "허용되지 않은 접속 경로입니다.");
            return;
        }
        if (origin.route() == IpBlockClientAddress.Route.INVALID_PROXY || origin.address() == null) {
            reject(response, HttpServletResponse.SC_BAD_REQUEST, "요청의 접속 주소를 확인할 수 없습니다.");
            return;
        }
        String address = origin.address();
        boolean blocked;
        try {
            blocked = blocks.isBlocked(address);
        } catch (DataAccessException | TransactionException failure) {
            reject(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "접속 허용 여부를 확인할 수 없습니다.");
            return;
        }
        if (blocked) {
            request.setAttribute(BLOCKED, Boolean.TRUE);
            rejectBlockedIp(request, response, blockedMessage.resolve(address, request));
            return;
        }
        chain.doFilter(request, response);
    }

    private void rejectBlockedIp(HttpServletRequest request, HttpServletResponse response, BlockedIpMessage.Text text) throws IOException {
        response.setHeader(HttpHeaders.CONTENT_LANGUAGE, text.language());
        if (!requestsHtml(request)) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, text.message());
            return;
        }

        prepareResponse(response, HttpServletResponse.SC_FORBIDDEN, MediaType.TEXT_HTML_VALUE);
        String message = HtmlUtils.htmlEscape(text.message());
        response.getWriter().write("""
                <!DOCTYPE html>
                <html lang="%s">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1">
                    <meta name="color-scheme" content="light dark">
                    <title>%s</title>
                </head>
                <body><main><h1 dir="auto">%s</h1></main></body>
                </html>
                """.formatted(text.language(), message, message));
    }

    private boolean requestsHtml(HttpServletRequest request) {
        String apiPath = request.getContextPath() + "/api";
        String path = request.getRequestURI();
        if (path.equals(apiPath) || path.startsWith(apiPath + "/")) return false;

        String accept = request.getHeader(HttpHeaders.ACCEPT);
        if (accept == null) return false;
        try {
            return MediaType.parseMediaTypes(accept).stream()
                    .anyMatch(type -> MediaType.TEXT_HTML.includes(type) && type.getQualityValue() > 0);
        } catch (InvalidMediaTypeException invalidAccept) {
            return false;
        }
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        prepareResponse(response, status, MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Map.of("result", -status, "message", message));
    }

    private void prepareResponse(HttpServletResponse response, int status, String contentType) {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(contentType);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    }
}

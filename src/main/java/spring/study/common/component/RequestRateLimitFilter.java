package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 26) // Preserve the permanent IP block response first.
public class RequestRateLimitFilter extends OncePerRequestFilter {
    private static final String RATE_LIMITED = RequestRateLimitFilter.class.getName() + ".limited";
    private final IpBlockClientAddress clientAddress;
    private final IpRequestRateLimiter limiter;
    private final ObjectMapper mapper;
    private final Set<String> assetPaths = new HashSet<>();

    public RequestRateLimitFilter(IpBlockClientAddress clientAddress, IpRequestRateLimiter limiter, ObjectMapper mapper,
                                  @Value("classpath*:/static/**/*.*") Resource[] assets) throws IOException {
        this.clientAddress = clientAddress;
        this.limiter = limiter;
        this.mapper = mapper;
        for (Resource asset : assets) {
            String url = asset.getURL().toExternalForm();
            assetPaths.add(url.substring(url.lastIndexOf("/static/") + "/static".length()));
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (request.getDispatcherType() != DispatcherType.REQUEST) return true;
        if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) return false;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return assetPaths.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean allowed;
        try {
            allowed = limiter.tryAcquire(clientAddress.resolve(request));
        } catch (DataAccessException unavailable) {
            reject(request, response, HttpStatus.SERVICE_UNAVAILABLE, "요청 한도를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");
            return;
        }
        if (!allowed) {
            request.setAttribute(RATE_LIMITED, Boolean.TRUE);
            reject(request, response, HttpStatus.TOO_MANY_REQUESTS, "초당 요청 한도 10회를 초과했습니다. 1초 후 다시 시도해 주세요.");
            return;
        }
        chain.doFilter(request, response);
    }

    public static boolean isRateLimitResponse(HttpServletRequest request, int status) {
        return status == HttpStatus.TOO_MANY_REQUESTS.value() && Boolean.TRUE.equals(request.getAttribute(RATE_LIMITED));
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, "1");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        if (!"HEAD".equals(request.getMethod())) {
            mapper.writeValue(response.getWriter(), Map.of("result", -status.value(), "message", message));
        }
    }
}

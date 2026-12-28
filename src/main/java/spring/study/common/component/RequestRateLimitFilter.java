package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.exception.RateLimitUnavailable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Component
public class RequestRateLimitFilter extends OncePerRequestFilter implements HandlerInterceptor {
    private final IpBlockClientAddress clientAddress;
    private final RequestRateLimiter limiter;
    private final ObjectMapper mapper;
    private final Set<String> assetPaths = new HashSet<>();

    public RequestRateLimitFilter(IpBlockClientAddress clientAddress, RequestRateLimiter limiter, ObjectMapper mapper,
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
        return HttpRatePolicy.isRead(request) && assetPaths.contains(request.getRequestURI().substring(request.getContextPath().length()));
    }

    // Only MVC knows whether the route missed every application controller. This budget cannot deny a real route.
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof ResourceHttpRequestHandler) || shouldNotFilter(request)) return true;
        RateLimit.Bucket identity = HttpRatePolicy.identity(SecurityContextHolder.getContext().getAuthentication(),
                clientAddress.resolve(request));
        if (identity.limit() == RateLimit.GUEST) limiter.check(RateLimit.UNKNOWN_ROUTE, identity.subject());
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            limiter.check(HttpRatePolicy.buckets(request, authentication, clientAddress.resolve(request)));
            // OAuth callbacks run in the security chain, outside MVC's exception handlers.
            chain.doFilter(request, response);
        } catch (RateLimitExceeded exceeded) {
            exceeded.mark(request);
            reject(request, response, HttpStatus.TOO_MANY_REQUESTS, exceeded.retryAfter(), exceeded.getMessage());
        } catch (RateLimitUnavailable unavailable) {
            reject(request, response, HttpStatus.SERVICE_UNAVAILABLE, "1", unavailable.getMessage());
        }
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String retry, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, retry);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        if (!"HEAD".equals(request.getMethod())) {
            mapper.writeValue(response.getWriter(), Map.of("result", -status.value(), "message", message));
        }
    }
}

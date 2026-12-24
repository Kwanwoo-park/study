package spring.study.common.component;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.util.List;

/** ALB probes have no originating client. This endpoint never dispatches to the application. */
@Component
@Order(IpBlockFilter.ORDER - 1)
public class AlbHealthCheckFilter extends OncePerRequestFilter {
    private static final String PATH = "/internal/health/alb";
    private final IpAddressRanges sources;
    private final ApplicationAvailability availability;

    public AlbHealthCheckFilter(
            @Value("${security.ip-block.alb-health-sources:${STUDY_ALB_HEALTH_SOURCES:}}") List<String> sources,
            ApplicationAvailability availability) {
        this.sources = new IpAddressRanges("security.ip-block.alb-health-sources", sources);
        this.availability = availability;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().equals(request.getContextPath() + PATH);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentLength(0);
        if (!isDirectProbe(request)) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setStatus(availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC
                ? HttpServletResponse.SC_OK : HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    }

    private boolean isDirectProbe(HttpServletRequest request) {
        return "GET".equals(request.getMethod()) && request.getQueryString() == null
                && sources.contains(ClientIpResolver.canonicalAddress(request.getRemoteAddr()))
                && "ELB-HealthChecker/2.0".equals(request.getHeader(HttpHeaders.USER_AGENT))
                && !IpBlockClientAddress.hasForwardedAddressHeader(request)
                && request.getHeader("X-Forwarded-Proto") == null
                && request.getHeader("X-Forwarded-Port") == null;
    }
}

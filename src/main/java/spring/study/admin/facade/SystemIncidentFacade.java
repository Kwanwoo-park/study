package spring.study.admin.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import spring.study.admin.component.ClientErrorIpBlocker;
import spring.study.admin.dto.IncidentRequestContext;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.RequestRateLimitFilter;
import spring.study.jwt.component.JwtAuthenticationFilter;

import java.time.Instant;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class SystemIncidentFacade {
    private static final Set<String> EXPECTED_MISSING = Set.of("/favicon.ico", "/service-worker.js",
            "/manifest.json", "/board/view", "/api/board/detail", "/api/board/view/delete");
    private final SystemIncidentService systemIncidentService;
    private final IpBlockClientAddress clientAddress;
    private final ClientErrorIpBlocker clientErrorIpBlocks;

    public void record(HttpServletRequest request, int status, Throwable error) {
        IncidentRequestContext context = request == null
                ? new IncidentRequestContext(null, null, null)
                : new IncidentRequestContext(request.getMethod(), request.getRequestURI(), clientAddress.resolve(request));
        if (request != null && status >= 400 && status < 500 && !isExpectedNotFound(request, status)
                && !RequestRateLimitFilter.isRateLimitResponse(request, status)
                && !JwtAuthenticationFilter.isAdminRequest(request)
                && clientAddress.canAutoBlock(context.ipAddress())) {
            try {
                String path = context.path();
                clientErrorIpBlocks.record(context.ipAddress(), Instant.now(), path.substring(0, Math.min(path.length(), 500)), status);
            } catch (RuntimeException errorRecordingAttempt) {
                log.error("4xx 자동 IP 차단 기록 저장 실패", errorRecordingAttempt);
            }
        }
        try {
            systemIncidentService.record(context, status, error);
        } catch (DataIntegrityViolationException | PessimisticLockingFailureException concurrentWrite) {
            // Another transaction can create the open record before this transaction inserts it.
            systemIncidentService.record(context, status, error);
        }
    }

    private boolean isExpectedNotFound(HttpServletRequest request, int status) {
        if (status != 404) return false;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return EXPECTED_MISSING.contains(path) || path.startsWith("/css/") || path.startsWith("/js/")
                || path.startsWith("/img/") || path.startsWith("/portfolio/");
    }
}

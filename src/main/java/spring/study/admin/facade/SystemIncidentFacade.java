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
import spring.study.jwt.component.JwtAuthenticationFilter;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class SystemIncidentFacade {
    private final SystemIncidentService systemIncidentService;
    private final IpBlockClientAddress clientAddress;
    private final ClientErrorIpBlocker clientErrorIpBlocks;

    public void record(HttpServletRequest request, int status, Throwable error) {
        IncidentRequestContext context = request == null
                ? new IncidentRequestContext(null, null, null)
                : new IncidentRequestContext(request.getMethod(), request.getRequestURI(), clientAddress.resolve(request));
        if (status >= 400 && status < 500 && !JwtAuthenticationFilter.isAdminRequest(request)
                && clientAddress.canAutoBlock(context.ipAddress())) {
            try {
                clientErrorIpBlocks.record(context.ipAddress(), Instant.now());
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
}

package spring.study.admin.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import spring.study.admin.dto.IncidentRequestContext;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.IpBlockClientAddress;

@Service
@RequiredArgsConstructor
public class SystemIncidentFacade {
    private final SystemIncidentService systemIncidentService;
    private final IpBlockClientAddress clientAddress;

    public void record(HttpServletRequest request, int status, Throwable error) {
        IncidentRequestContext context = request == null
                ? new IncidentRequestContext(null, null, null)
                : new IncidentRequestContext(request.getMethod(), request.getRequestURI(), clientAddress.resolve(request));
        try {
            systemIncidentService.record(context, status, error);
        } catch (DataIntegrityViolationException | PessimisticLockingFailureException concurrentWrite) {
            // Another transaction can create the open record before this transaction inserts it.
            systemIncidentService.record(context, status, error);
        }
    }
}

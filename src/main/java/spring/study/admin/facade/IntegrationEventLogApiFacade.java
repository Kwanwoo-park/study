package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import spring.study.admin.entity.IntegrationEventLogBroker;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import org.springframework.stereotype.Service;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.common.web.ApiResponses;

@Service
@RequiredArgsConstructor
public class IntegrationEventLogApiFacade {
    private final IntegrationEventLogService eventLogs;

    public ResponseEntity<?> list(IntegrationEventLogBroker broker, IntegrationEventLogOperation operation, IntegrationEventLogOutcome outcome, Long beforeId, int hours) {
        return ApiResponses.object(eventLogs.find(broker, operation, outcome, beforeId, hours));
    }

    public ResponseEntity<?> detail(long id) {
        return ApiResponses.object(eventLogs.findById(id));
    }
}

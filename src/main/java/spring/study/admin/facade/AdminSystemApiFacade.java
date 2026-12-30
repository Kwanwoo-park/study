package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.common.component.BusinessResponse;
import spring.study.common.service.OnlineUserService;
import spring.study.admin.component.ApiMetrics;
import spring.study.admin.component.ChatConnections;
import spring.study.admin.component.RedisMonitor;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.component.SystemResourceMonitor;
import spring.study.admin.service.SystemDiagnosticsService;
import spring.study.chat.service.ChatPresenceService;
import spring.study.common.component.SchemaVersion;
import spring.study.common.web.ApiResponses;
import spring.study.kafka.dto.KafkaQueueCounts;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.member.dto.MobileCapabilities;
import spring.study.playground.component.RooftopRoom;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminSystemApiFacade {
    private final OnlineUserService onlineUserService;
    private final ChatPresenceService chatPresenceService;
    private final ChatConnections chatConnections;
    private final KafkaOutboxEventService outboxEventService;
    private final SystemDiagnosticsService diagnostics;
    private final SystemResourceMonitor resources;
    private final RedisMonitor redis;
    private final RooftopRoom rooftop;
    private final DeploymentMetadata deploymentMetadata;
    private final ApiMetrics metrics;
    private final SchemaVersion schemaVersion;

    public ResponseEntity<?> systemStatus() {
        Map<String, Object> status = resources.status();

        status.put("result", 1L);
        status.put("redis", redis.memorySnapshot());
        status.put("deployment", deploymentMetadata.snapshot());
        status.put("apiMetrics", metrics.snapshot());
        status.put("schemaVersion", schemaVersion.current());
        status.put("mobileFeatures", MobileCapabilities.CURRENT.features());
        status.put("traffic", traffic());
        status.put("queues", queues());

        return ApiResponses.ok(status);
    }

    public ResponseEntity<?> performance(Long since) {
        Map<String, Object> status = resources.performance(since);
        status.put("result", 1L);
        return ApiResponses.ok(status);
    }

    public ResponseEntity<ApiResponses.Payload<RedisOverview>> redisOverview(RedisOverview.Target target) {
        return ApiResponses.object(redis.overview(target));
    }

    public ResponseEntity<?> systemProcesses(String sort) {
        if (!"cpu".equals(sort) && !"memory".equals(sort)) {
            return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(
                    Map.of("message", "프로세스 정렬 기준을 확인해 주세요.")));
        }
        return ApiResponses.ok(Map.of(
                "result", 1L,
                "process", diagnostics.processes(sort)
        ));
    }

    public ResponseEntity<?> systemDisk(String root, String path, int page) {
        try {
            return ApiResponses.ok(Map.of(
                    "result", 1L,
                    "disk", diagnostics.disk(root, path, page)
            ));
        } catch (IllegalArgumentException error) {
            return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of("message", error.getMessage())));
        }
    }

    public record Traffic(Integer activeSessions, Long activeChatParticipants, long activeWebSockets) {}

    private Traffic traffic() {
        try {
            return new Traffic(onlineUserService.countOnline(), chatPresenceService.countActiveConnections(), chatConnections.count());
        } catch (DataAccessException unavailable) {
            // A failed Redis read should not hide CPU, memory or JVM diagnostics.
            return new Traffic(null, null, chatConnections.count());
        }
    }

    private Map<String, Object> queues() {
        KafkaQueueCounts kafka = outboxEventService.counts();

        return Map.of(
                "rooftopPending", rooftop.pendingCount(),
                "kafkaPending", kafka.pending(),
                "kafkaDeadLetters", kafka.failed()
        );
    }
}

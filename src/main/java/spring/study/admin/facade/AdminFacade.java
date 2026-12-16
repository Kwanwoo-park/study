package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.admin.component.SystemResourceMonitor;
import spring.study.admin.component.ApiMetrics;
import spring.study.admin.component.ChatConnections;
import spring.study.common.component.SchemaVersion;
import spring.study.member.dto.MobileCapabilities;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.dto.AdminNewBoardResponseDto;
import spring.study.admin.dto.SystemIncidentResponseDto;
import spring.study.admin.service.SystemIncidentService;
import spring.study.admin.service.SystemDiagnosticsService;
import spring.study.board.service.BoardService;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatPresenceService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.service.IpLocationService;
import spring.study.jwt.dto.AdminTokenSessionResponse;
import spring.study.jwt.entity.RefreshToken;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.kafka.dto.KafkaQueueCounts;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminFacade {
    private final ChatRoomService rooms;
    private final MemberService memberService;
    private final BoardService boardService;
    private final IpLocationService ipLocationService;
    private final ChatMessageService chatMessageService;
    private final SystemIncidentService incidents;
    private final OnlineUserService onlineUserService;
    private final RefreshTokenService refreshTokenService;
    private final ChatPresenceService chatPresenceService;
    private final ChatConnections chatConnections;
    private final KafkaOutboxEventService outboxEventService;
    private final SystemDiagnosticsService diagnostics;
    private final SystemResourceMonitor resources;
    private final DeploymentMetadata deploymentMetadata;
    private final ApiMetrics metrics;
    private final SchemaVersion schemaVersion;

    public ResponseEntity<?> memberOnline() {
        List<Long> userIds = onlineUserService.findOnlineMemberIds().stream().toList();
        long count = userIds.size();

        List<Member> list = memberService.findMember(userIds);

        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "count", count,
                "list", list
        ));
    }

    public ResponseEntity<?> newMember() {
        LocalDateTime end = LocalDateTime.now(), start = end.minusDays(1);

        List<Member> list = memberService.findNewUser(start, end);
        int count = list.size();

        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "count", count,
                "list", list
        ));
    }

    public ResponseEntity<?> newBoard() {
        LocalDateTime end = LocalDateTime.now(), start = end.minusDays(7);

        List<AdminNewBoardResponseDto> list = boardService.findNewBoard(start, end).stream()
                .map(AdminNewBoardResponseDto::new)
                .toList();
        int count = list.size();

        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "count", count,
                "list", list
        ));
    }

    public ResponseEntity<?> chatRooms(String query, int page) {
        var result = rooms.adminRooms(query, page);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "rooms", result.getContent(), "hasNext", result.hasNext(), "offset", result.getPageable().getOffset()));
    }

    public ResponseEntity<?> chatRooms() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("rooms", rooms.adminRooms()));
    }

    public ResponseEntity<?> chattingActive() {
        LocalDateTime end = LocalDateTime.now(), start = end.minusHours(1);

        List<ChatRoom> list = chatMessageService.findActiveChatting(start, end).stream()
                .map(ChatMessage::getRoom)
                .distinct()
                .toList();
        int count = list.size();

        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "count", count,
                "list", list
        ));
    }

    public ResponseEntity<?> systemStatus() {
        Map<String, Object> status = resources.status();

        status.put("result", 1L);
        status.put("disk", DiskUsedPercent());
        status.put("jvm", JVMHeap());
        status.put("deployment", deploymentMetadata.snapshot());
        status.put("apiMetrics", metrics.snapshot());
        status.put("schemaVersion", schemaVersion.current());
        status.put("mobileFeatures", MobileCapabilities.CURRENT.features());
        status.put("traffic", Traffic());
        status.put("queues", KafkaQueue());

        return ResponseEntity.ok(status);
    }

    public ResponseEntity<?> systemProcesses() {
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "process", diagnostics.processes()
        ));
    }

    public ResponseEntity<?> systemDisk(String root, String path, int page) {
        try {
            return ResponseEntity.ok(Map.of(
                    "result", 1L,
                    "disk", diagnostics.disk(root, path, page)
            ));
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
        }
    }

    public ResponseEntity<?> systemIncidents() {
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "unacknowledgedCount", incidents.countUnacknowledged(),
                "deployment", deploymentMetadata.snapshot(),
                "list", incidents.recentPending().stream()
                        .map(incident ->
                                new SystemIncidentResponseDto(incident, ipLocationService.find(incident.getRequestIp()))
                        )
                        .toList()
        ));
    }

    public ResponseEntity<?> incidentLocation(long id) {
        String ip = incidents.findRequestIp(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ipLocationService.find(ip));
    }

    public ResponseEntity<?> tokenSessions() {
        List<RefreshToken> tokens = refreshTokenService.findAllMemberIds();
        Map<Long, Member> members = memberService.findAllById(tokens.stream().map(RefreshToken::getMemberId).distinct().toList());

        List<AdminTokenSessionResponse> sessions = tokens.stream()
                .map(token -> {
                    Member member = members.get(token.getMemberId());
                    String email = member == null ? "탈퇴한 회원" : member.getEmail();

                    return new AdminTokenSessionResponse(token, email, ipLocationService.find(token.getIpAddress()));
                })
                .toList();
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "count", sessions.size(),
                "list", sessions
        ));
    }

    public ResponseEntity<?> acknowledgeIncident(Long id) {
        incidents.acknowledge(id);
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "message", "장애 기록을 확인 처리했습니다"
        ));
    }

    public ResponseEntity<?> acknowledgeAllIncidents() {
        int acknowledgedCount = incidents.acknowledgeAll();
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "acknowledgedCount", acknowledgedCount,
                "message", acknowledgedCount > 0
                        ? acknowledgedCount + "건의 장애 기록을 모두 확인 처리했습니다"
                        : "확인할 장애 기록이 없습니다"
        ));
    }

    public ResponseEntity<?> memberPermit(MemberRequestDto requestDto) {
        Long targetMemberId = requestDto.getId();

        if (targetMemberId == null && requestDto.getEmail() != null && !requestDto.getEmail().isBlank()) {
            targetMemberId = memberService.findMember(requestDto.getEmail()).getId();
        }

        memberService.activate(targetMemberId);

        return ResponseEntity.ok(Map.of(
                "result", memberService.updateRole(targetMemberId, Role.USER)
        ));
    }

    public ResponseEntity<?> memberDeny(MemberRequestDto requestDto) {
        Long targetMemberId = requestDto.getId();

        if (targetMemberId == null && requestDto.getEmail() != null && !requestDto.getEmail().isBlank()) {
            targetMemberId = memberService.findMember(requestDto.getEmail()).getId();
        }

        memberService.ban(targetMemberId);

        return ResponseEntity.ok(Map.of(
                "result", memberService.updateRole(targetMemberId, Role.DENIED)
        ));
    }

    private Map<String, Object> DiskUsedPercent() {
        File root = new File("/");

        long totalDisk = root.getTotalSpace();
        long freeDisk = root.getFreeSpace();
        long usedDisk = totalDisk - freeDisk;

        return Map.of(
                "usedBytes", usedDisk,
                "totalBytes", totalDisk,
                "usedPercent", percent(usedDisk, totalDisk)
        );
    }

    private Map<String, Object> JVMHeap() {
        Runtime runtime = Runtime.getRuntime();
        RuntimeMXBean runtimeMxBean = ManagementFactory.getRuntimeMXBean();

        long maxHeap = runtime.maxMemory();
        long usedHeap = runtime.totalMemory() - runtime.freeMemory();

        return Map.of(
                "heapUsedBytes", usedHeap,
                "heapMaxBytes", maxHeap,
                "heapUsedPercent", percent(usedHeap, maxHeap),
                "uptimeMillis", runtimeMxBean.getUptime(),
                "uptime", formatDuration(Duration.ofMillis(runtimeMxBean.getUptime())),
                "startedAt", LocalDateTime.now().minus(Duration.ofMillis(runtimeMxBean.getUptime())).toString()
        );
    }

    private Map<String, Object> Traffic() {
        return Map.of(
                "activeSessions", onlineUserService.findOnlineMemberIds().size(),
                "activeChatParticipants", chatPresenceService.countActiveConnections(),
                "activeWebSockets", chatConnections.count()
        );
    }

    private Map<String, Object> KafkaQueue() {
        KafkaQueueCounts kafka = outboxEventService.counts();

        return Map.of(
                "kafkaPending", kafka.pending(),
                "kafkaDeadLetters", kafka.failed()
        );
    }

    private double percent(long used, long total) {
        if (total <= 0) {
            return 0D;
        }

        return Math.round((used * 1000D) / total) / 10D;
    }

    private String formatDuration(Duration duration) {
        long days = duration.toDays();
        long hours = duration.toHoursPart();
        long minutes = duration.toMinutesPart();

        if (days > 0) {
            return days + "일 " + hours + "시간 " + minutes + "분";
        }

        if (hours > 0) {
            return hours + "시간 " + minutes + "분";
        }

        return minutes + "분";
    }
}

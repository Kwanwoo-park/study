package spring.study.notification.facade;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.event.TransactionalEventListener;
import spring.study.chat.component.SessionRevocationRelay;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.dto.DeviceSessionRevoked;
import spring.study.jwt.service.RefreshTokenService;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.dto.PageView;
import spring.study.common.service.EmitterService;
import spring.study.common.service.OnlineUserService;
import spring.study.member.entity.Member;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.service.NotificationService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationApiFacade {
    public static final String READ_CHANNEL = "notification-read-events";

    private final ObjectMapper objectMapper;
    private final IntegrationEventLogService eventLogs;
    private final NotificationService notificationService;
    private final EmitterService emitterService;
    private final OnlineUserService onlineUserService;
    private final IpBlockClientAddress clientAddress;
    private final IpBlockService blocks;
    private final RefreshTokenService sessions;
    private final Map<String, LiveStream> streams = new java.util.concurrent.ConcurrentHashMap<>();

    private record LiveStream(String session, SseEmitter emitter) {}

    @TransactionalEventListener
    public void revoked(DeviceSessionRevoked event) {
        streams.values().stream().filter(s -> s.session.equals(event.sessionId())).forEach(s -> s.emitter.complete());
    }

    @EventListener
    public void remote(SessionRevocationRelay.RemoteClose event) {
        revoked(new DeviceSessionRevoked(event.sessionId()));
    }

    public SseEmitter stream(Member member, HttpServletRequest request) {
        String id = member.getId().toString();
        String emitterId = id + "_" + java.util.UUID.randomUUID();

        String address = clientAddress.resolve(request);
        String session = (String) request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        if (session == null || session.isBlank())
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        Long owner = member.getId();
        SseEmitter emitter = emitterService.addEmitter(emitterId,
                () -> blocks.permits(address) && sessions.isSessionValid(session, owner));

        onlineUserService.connectWeb(id);

        emitter.onCompletion(() -> disconnect(id, emitterId));
        emitter.onTimeout(() -> disconnect(id, emitterId));
        emitter.onError(e -> disconnect(id, emitterId));
        streams.put(emitterId, new LiveStream(session, emitter));

        Map<String, Object> events = emitterService.findCachedEvents(id);

        try {
            events.values().stream()
                    .filter(event -> !(event instanceof NotificationRealtimeEvent notification) || !"READ".equals(notification.readStatus()))
                    .forEach(event -> sendToClient(emitter, emitterId, event));

            emitter.send(SseEmitter.event().reconnectTime(3000).name("connect").data("connected"));
        } catch (IOException e) {
            disconnect(extractMemberId(emitterId), emitterId);
        }

        return emitter;
    }

    public ResponseEntity<?> load(Member member) {
        return load(member, 0, 100);
    }

    public ResponseEntity<?> load(Member member, int page, int size) {
        int resolvedPage = Math.max(page, 0);
        int resolvedSize = Math.min(Math.max(size, 1), 100);
        List<Notification> list = notificationService.findByMember(member, resolvedPage, resolvedSize);
        long totalCount = notificationService.countByMember(member);

        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "list", list,
                "totalCount", totalCount,
                "nextCursor", PageView.nextCursor(resolvedPage, resolvedSize, totalCount)
        ));
    }

    public ResponseEntity<?> count(Member member) {
        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "count", notificationService.countUnread(member)
        ));
    }

    public ResponseEntity<?> history(Member member, Group group, NotificationPeriod period,
                                     LocalDateTime asOf, LocalDateTime beforeTime, Long beforeId) {
        return ResponseEntity.ok(notificationService.findHistory(member, group, period, asOf, beforeTime, beforeId));
    }

    public ResponseEntity<?> delete(Long id, Member member) {
        notificationService.delete(id, member);
        return ResponseEntity.ok(Map.of("result", 10L));
    }

    public ResponseEntity<?> loadByGroup(Member member, Group group) {
        List<Notification> list = notificationService.findByMemberAndGroup(member, group);
        long totalCount = notificationService.countByMemberAndGroup(member, group);

        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "list", list,
                "totalCount", totalCount
        ));
    }

    public ResponseEntity<?> updateAsRead(Long id, Member member) {
        Notification notification = notificationService.findById(id);

        if (notification.getMember() == null || !notification.getMember().getId().equals(member.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "result", -403L,
                    "message", "본인의 알림만 변경할 수 있습니다"
            ));
        }

        notificationService.updateRead(id);

        return ResponseEntity.ok(Map.of(
                "result", 10L
        ));
    }

    public ResponseEntity<?> updateAllAsRead(Member member) {
        LocalDateTime readBefore = LocalDateTime.now();
        return ResponseEntity.ok(Map.of(
                "result", notificationService.updateAllRead(member, readBefore),
                "readBefore", readBefore
        ));
    }

    public void onMessage(Message message) {
        Long notificationId = null;
        String id;

        IntegrationEventLogRoute route = READ_CHANNEL.equals(new String(message.getChannel(), StandardCharsets.UTF_8)) ? IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ : IntegrationEventLogRoute.REALTIME_NOTIFICATION;

        try {
            if (route == IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ) {
                NotificationReadState read = objectMapper.readValue(message.getBody(), NotificationReadState.class);
                notificationId = read.notificationId();

                emitterService.applyReadState(read).forEach((key, emitter) -> {
                    try {
                        emitter.send(SseEmitter.event().name("notification-read").data(read));
                    } catch (IOException | IllegalStateException exception) {
                        disconnect(read.memberId().toString(), key);
                    }
                });

                eventLogs.record(route, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SUCCESS, notificationId, 1, null);
                return;
            }

            NotificationRealtimeEvent event = objectMapper.readValue(new String(message.getBody(), StandardCharsets.UTF_8), NotificationRealtimeEvent.class);

            notificationId = event.id();
            id = event.memberId().toString();

            Map<String, SseEmitter> sseEmitters = emitterService.find(id);
            Object accepted = emitterService.saveEventCache(id, event);

            sseEmitters.forEach((key, emitter) -> sendToClient(emitter, key, accepted));

            eventLogs.record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.SUCCESS, notificationId, 1, null);
        } catch (Exception exception) {
            eventLogs.record(route, IntegrationEventLogOperation.CONSUME, IntegrationEventLogOutcome.FAILED, notificationId, 1, exception);
            log.error("Redis 실시간 알림 처리 실패", exception);
        }
    }

    private void sendToClient(SseEmitter emitter, String emitterId, Object data) {
        try {
            emitter.send(SseEmitter.event()
                    .reconnectTime(3000)
                    .id(emitterId)
                    .name("notification")
                    .data(data)
            );
        } catch (IOException e) {
            log.debug("SSE Connection closed: {}", emitterId);
            disconnect(extractMemberId(emitterId), emitterId);
        }
    }

    private String extractMemberId(String emitterId) {
        int separatorIndex = emitterId.indexOf("_");

        return separatorIndex < 0 ? emitterId : emitterId.substring(0, separatorIndex);
    }

    private void disconnect(String id, String emitterId) {
        streams.remove(emitterId);
        emitterService.deleteById(emitterId);

        if (!emitterService.findMemberEmitters(id).isEmpty())
            return;

        emitterService.deleteAll(id);
        onlineUserService.disconnectWeb(id);
    }
}

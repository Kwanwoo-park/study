package spring.study.notification.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.common.dto.PageView;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.notification.component.NotificationStreams;
import spring.study.notification.dto.NotificationItem;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.entity.Status;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class NotificationApiFacade {
    private final NotificationService notificationService;
    private final NotificationStreams streams;

    public SseEmitter stream(Member member, HttpServletRequest request) {
        return streams.open(member, request);
    }

    public ResponseEntity<?> load(Member member) {
        return load(member, 0, 100);
    }

    public ResponseEntity<?> load(Member member, int page, int size) {
        Page<NotificationItem> inbox = notificationService.findInbox(member, null, page, size);

        return ApiResponses.ok(Map.of(
                "list", inbox.getContent(),
                "totalCount", inbox.getTotalElements(),
                "nextCursor", PageView.nextCursor(inbox.getNumber(), inbox.hasNext())
        ));
    }

    public ResponseEntity<?> count(Member member) {
        return ApiResponses.ok(Map.of(
                "count", notificationService.countUnread(member)
        ));
    }

    public ResponseEntity<?> history(Member member, Group group, NotificationPeriod period, LocalDateTime asOf, LocalDateTime beforeTime, Long beforeId, Status beforeStatus) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notificationService.findHistory(member, group, period, asOf, beforeTime, beforeId, beforeStatus));
    }

    public ResponseEntity<?> delete(Long id, Member member) {
        notificationService.delete(id, member);
        return ApiResponses.ok();
    }

    public ResponseEntity<?> loadByGroup(Member member, Group group) {
        Page<NotificationItem> inbox = notificationService.findInbox(member, group, 0, 100);

        return ApiResponses.ok(Map.of(
                "list", inbox.getContent(),
                "totalCount", inbox.getTotalElements()
        ));
    }

    public ResponseEntity<?> updateAsRead(Long id, Member member) {
        if (!notificationService.markReadIfOwner(id, member)) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "result", -403L,
                    "message", "본인의 알림만 변경할 수 있습니다"
            ));
        }
        return ApiResponses.ok();
    }

    public ResponseEntity<?> updateAllAsRead(Member member) {
        LocalDateTime readBefore = LocalDateTime.now();
        return ApiResponses.ok(Map.of(
                "result", notificationService.updateAllRead(member, readBefore),
                "readBefore", readBefore
        ));
    }
}

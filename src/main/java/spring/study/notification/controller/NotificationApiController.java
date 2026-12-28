package spring.study.notification.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.facade.NotificationApiFacade;

import java.time.LocalDateTime;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/notification")
public class NotificationApiController {
    private final JwtManager jwtManager;
    private final NotificationApiFacade notificationFacade;

    @GetMapping(value = "/stream", produces = "text/event-stream")
    public SseEmitter streamNotification(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return null;

        return notificationFacade.stream(member, request);
    }

    @GetMapping("/load")
    public ResponseEntity<?> loadNotification(@RequestParam(defaultValue = "0") int cursor,
                                              @RequestParam(defaultValue = "100") int limit) {
        Member member = jwtManager.requireMember();
        return notificationFacade.load(member, cursor, limit);
    }

    @GetMapping({"/count/unread", "/count/Unread"})
    public ResponseEntity<?> countUnread() {
        Member member = jwtManager.requireMember();
        return notificationFacade.count(member);
    }

    @GetMapping("/history")
    public ResponseEntity<?> history(@RequestParam(defaultValue = "DAY") NotificationPeriod period,
                                     @RequestParam(required = false) Group group,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime asOf,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime beforeTime,
                                     @RequestParam(required = false) Long beforeId) {
        Member member = jwtManager.requireMember();
        return notificationFacade.history(member, group, period, asOf, beforeTime, beforeId);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return notificationFacade.delete(id, member);
    }

    @GetMapping("/sort/{group}")
    public ResponseEntity<?> sortGroup(@PathVariable Group group) {
        Member member = jwtManager.requireMember();
        return notificationFacade.loadByGroup(member, group);
    }

    @PatchMapping("/mark-as-read")
    public ResponseEntity<?> updateAsRead(@RequestParam Long id) {
        Member member = jwtManager.requireMember();
        return notificationFacade.updateAsRead(id, member);
    }

    @PatchMapping("/mark-all-as-read")
    public ResponseEntity<?> updateAllAsRead() {
        Member member = jwtManager.requireMember();
        return notificationFacade.updateAllAsRead(member);
    }
}

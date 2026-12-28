package spring.study.organizer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import spring.study.admin.dto.DeploymentInfo;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.organizer.facade.ReminderApiFacade;
import spring.study.organizer.facade.RoomPlannerApiFacade;

import java.time.YearMonth;
import java.util.Map;

@Controller
@RequiredArgsConstructor
public class OrganizerController {
    private final JwtManager auth;
    private final PersonalOrganizer personal;
    private final RoomPlannerApiFacade rooms;
    private final ReminderApiFacade reminders;
    private final ChatSendApiFacade chat;
    private final CalendarService calendar;
    private final spring.study.admin.component.DeploymentMetadata deployment;

    @ModelAttribute("viewer")
    Member viewer(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Member me = auth.getLoginMember();
        if (me == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (!"GET".equals(request.getMethod()) && !"1".equals(request.getHeader("X-Study-Action")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return me;
    }

    @GetMapping("/organizer")
    public ResponseEntity<Void> page(@RequestParam(defaultValue = "calendar") String tab,
                                     @RequestParam(required = false) String room,
                                     @RequestParam(required = false) String date,
                                     @RequestParam(required = false) String embedded) {
        String section = switch (tab) {
            case "rooms" -> "chat";
            case "folders", "trash", "quiet", "reports" -> tab;
            default -> "month";
        };
        UriComponentsBuilder destination = UriComponentsBuilder.fromPath("/studio");
        if (section.equals("chat") && room != null && !room.isBlank()) {
            destination.queryParam("room", "{room}");
        }
        if (section.equals("month") && date != null && date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            destination.queryParam("date", date);
        }
        if (embedded != null) destination.queryParam("embedded", "1");
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(destination.fragment(section).encode().buildAndExpand(room).toUri()).build();
    }

    @GetMapping("/api/organizer/compatibility")
    @ResponseBody
    public Object compatibility() {
        DeploymentInfo build = deployment.snapshot();
        String commit = build.commit();
        return Map.of("version", commit.isBlank() ? "개발 빌드" : commit.substring(0, Math.min(commit.length(), 12)),
                "features", spring.study.member.dto.MobileCapabilities.CURRENT.features());
    }

    @GetMapping("/api/organizer")
    @ResponseBody
    public PersonalOrganizer.Summary overview(@ModelAttribute(value = "viewer", binding = false) Member me) { return personal.summary(me); }

    @GetMapping("/api/organizer/calendar/{month}")
    @ResponseBody
    public Object month(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String month) {
        if (!month.matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])")) throw new IllegalArgumentException("연월을 확인해 주세요.");
        return calendar.month(me, YearMonth.parse(month));
    }

    @GetMapping("/api/organizer/bookmarks")
    @ResponseBody
    public Object bookmarks(@ModelAttribute(value = "viewer", binding = false) Member me) { return personal.bookmarks(me); }

    @GetMapping("/api/organizer/rooms")
    @ResponseBody
    public Object rooms(@ModelAttribute(value = "viewer", binding = false) Member me) { return rooms.list(me); }

    @GetMapping("/api/organizer/rooms/{room}")
    public ResponseEntity<Map<String, Object>> detail(@ModelAttribute(value = "viewer", binding = false) Member me,
                                                       @PathVariable String room) {
        return ApiResponses.ok(rooms.detail(me, room));
    }

    @PostMapping(value = "/api/organizer/quiet", consumes = "application/json")
    @ResponseBody
    public void quiet(@ModelAttribute(value = "viewer", binding = false) Member me, @RequestBody PersonalOrganizer.Quiet data) {
        personal.quiet(me, data);
    }

    @PostMapping(value = "/api/organizer/trash/{id}/restore", consumes = "application/json")
    @ResponseBody
    public void restore(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable long id, @RequestBody Map<String, String> data) {
        personal.trash(me, id, true);
    }

    @PostMapping(value = "/api/organizer/trash/{id}/erase", consumes = "application/json")
    @ResponseBody
    public void erase(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable long id, @RequestBody Map<String, String> data) {
        personal.trash(me, id, false);
    }

    @PostMapping(value = "/api/organizer/bookmarks/{id}", consumes = "application/json")
    @ResponseBody
    public void folder(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable long id, @RequestBody Map<String, String> data) {
        personal.folder(me, id, data.get("folder"));
    }

    @PostMapping(value = "/api/organizer/rooms/{room}/settings", consumes = "application/json")
    @ResponseBody
    public void settings(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String room, @RequestBody RoomPlanner.Settings data) {
        rooms.settings(me, room, data);
    }

    @PostMapping(value = "/api/organizer/rooms/{room}/notice", consumes = "application/json")
    @ResponseBody
    public void notice(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String room, @RequestBody Map<String, String> data) {
        rooms.notice(me, room, data.get("id"));
    }

    @PostMapping(value = "/api/organizer/rooms/{room}/schedule", consumes = "application/json")
    @ResponseBody
    public void schedule(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String room, @RequestBody RoomPlanner.Schedule data) {
        rooms.schedule(me, room, data);
    }

    @PostMapping(value = "/api/organizer/rooms/{room}/meeting", consumes = "application/json")
    @ResponseBody
    public void meeting(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String room, @RequestBody RoomPlanner.Meeting data) {
        rooms.confirm(me, room, data);
    }

    @PostMapping(value = "/api/organizer/cancel/{id}", consumes = "application/json")
    @ResponseBody
    public void cancel(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String id, @RequestBody Map<String, String> data) {
        personal.cancel(me, id);
    }

    @PostMapping(value = "/api/organizer/notifications/{id}", consumes = "application/json")
    @ResponseBody
    public void respond(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable long id, @RequestBody PersonalOrganizer.Action data) {
        if ("READ".equals(data.action())) {
            chat.readNotification(me, id);
        } else if ("REPLY".equals(data.action())) {
            chat.replyToNotification(me, id, data.key(), data.text());
        } else {
            reminders.respond(me, id, data.action());
        }
    }

    @PostMapping(value = "/api/organizer/rooms/{room}/invite", consumes = "application/json")
    @ResponseBody
    public void invite(@ModelAttribute(value = "viewer", binding = false) Member me, @PathVariable String room, @RequestBody Map<String, String> data) {
        chat.inviteToRooftop(me, room);
    }
}

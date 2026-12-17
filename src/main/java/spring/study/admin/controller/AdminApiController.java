package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.facade.AdminAppealFacade;
import spring.study.admin.facade.AdminFacade;
import spring.study.admin.facade.AdminSystemFacade;
import spring.study.appeal.entity.AppealStatus;
import spring.study.chat.facade.AudioCallFacade;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.dto.ForbiddenChangeRequestDto;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.facade.ForbiddenFacade;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberWithdrawalFacade;
import spring.study.report.dto.ReportProcessRequestDto;
import spring.study.report.entity.ReportStatus;
import spring.study.report.facade.ReportFacade;

import java.util.function.Function;
import java.util.function.Supplier;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin")
public class AdminApiController {
    private final JwtManager jwtManager;
    private final CommonFacade commonFacade;
    private final AdminFacade adminFacade;
    private final AdminSystemFacade system;
    private final AdminAppealFacade appeals;
    private final AudioCallFacade audioCallFacade;
    private final MemberWithdrawalFacade withdrawal;
    private final ForbiddenFacade forbiddenFacade;
    private final ReportFacade reportFacade;

    @PatchMapping("/member/permit")
    public ResponseEntity<?> memberPermit(@RequestBody MemberRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.memberPermit(requestDto));
    }

    @PatchMapping("/member/deny")
    public ResponseEntity<?> memberDeny(@RequestBody MemberRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.memberDeny(requestDto));
    }

    @DeleteMapping("/member/withdrawal")
    public ResponseEntity<?> memberWithdrawal(@RequestParam String email, HttpServletRequest request) {
        return asAdmin(request, member -> withdrawal.deleteMember(email));
    }

    @PostMapping("/forbidden/word/save")
    public ResponseEntity<?> forbiddenWordSave(@RequestBody ForbiddenRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> forbiddenFacade.wordSave(requestDto));
    }

    @PatchMapping("/forbidden/word/change/examine")
    public ResponseEntity<?> changeToExamine(@RequestBody ForbiddenChangeRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> forbiddenFacade.updateStatus(Status.EXAMINE, requestDto));
    }

    @PatchMapping("/forbidden/word/change/approval")
    public ResponseEntity<?> changeToApproval(@RequestBody ForbiddenChangeRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> forbiddenFacade.updateStatus(Status.APPROVAL, requestDto));
    }

    @GetMapping("/report")
    public ResponseEntity<?> findReports(HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.findAll(ReportStatus.PENDING, 0, 10));
    }

    @GetMapping("/report/pending")
    public ResponseEntity<?> findPendingReports(HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.findAllByStatus(ReportStatus.PENDING));
    }

    @GetMapping("/report/reviewing")
    public ResponseEntity<?> findReviewingReports(HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.findAllByStatus(ReportStatus.REVIEWING));
    }

    @GetMapping("/report/history")
    public ResponseEntity<?> findReportHistory(@RequestParam(required = false) ReportStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "10") int size, HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.findHistory(status, page, size));
    }

    @GetMapping("/report/{id}")
    public ResponseEntity<?> findReport(@PathVariable Long id, HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.findById(id));
    }

    @PatchMapping("/report/{id}")
    public ResponseEntity<?> processReport(@PathVariable Long id, @Valid @RequestBody ReportProcessRequestDto requestDto, HttpServletRequest request) {
        return asAdmin(request, member -> reportFacade.process(id, requestDto, member));
    }

    @GetMapping("/appeal")
    public ResponseEntity<?> findAppeals(@RequestParam(defaultValue = "PENDING") AppealStatus status,
                                         @RequestParam(defaultValue = "false") boolean history,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         HttpServletRequest request) {
        return asAdmin(request, member -> appeals.findAppeals(history ? null : status, page, size));
    }

    @PatchMapping("/appeal/{appealId}/unblock")
    public ResponseEntity<?> acceptAppealAndUnblock(@PathVariable Long appealId, HttpServletRequest request) {
        return asAdmin(request, member -> appeals.acceptAppeal(appealId));
    }

    @PatchMapping("/appeal/{appealId}/reject")
    public ResponseEntity<?> rejectAppeal(@PathVariable Long appealId, HttpServletRequest request) {
        return asAdmin(request, member -> appeals.rejectAppeal(appealId));
    }

    @GetMapping("/member/online")
    public ResponseEntity<?> memberOnline(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.memberOnline());
    }

    @GetMapping("/member/new")
    public ResponseEntity<?> newMember(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.newMember());
    }

    @GetMapping("/board/new")
    public ResponseEntity<?> newBoard(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.newBoard());
    }

    @GetMapping("/chat/rooms")
    public ResponseEntity<?> chatRooms(@RequestParam(required = false) Integer page,
                                       @RequestParam(defaultValue = "") String query, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return ResponseEntity.status(403).build();
        if (page == null && query.isEmpty()) return adminFacade.chatRooms();
        return adminFacade.chatRooms(query, page == null ? 0 : page);
    }

    @GetMapping("/chat/active")
    public ResponseEntity<?> chattingActive(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.chattingActive());
    }

    @GetMapping("/system/status")
    public ResponseEntity<?> systemStatus(HttpServletRequest request) {
        return asAdmin(request, member -> system.systemStatus());
    }

    @GetMapping("/redis/overview")
    public ResponseEntity<?> redisOverview(@RequestParam(defaultValue = "SERVICE") RedisOverview.Target target,
                                           HttpServletRequest request) {
        return readSystem(request, () -> system.redisOverview(target));
    }

    @GetMapping("/system/processes")
    public ResponseEntity<?> systemProcesses(HttpServletRequest request) {
        return readSystem(request, () -> system.systemProcesses());
    }

    @GetMapping("/system/disk")
    public ResponseEntity<?> systemDisk(@RequestParam(defaultValue = "project") String root, @RequestParam(defaultValue = "") String path, @RequestParam(defaultValue = "0") int page, HttpServletRequest request) {
        return readSystem(request, () -> system.systemDisk(root, path, page));
    }

    @GetMapping("/system/incidents")
    public ResponseEntity<?> systemIncidents(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.systemIncidents());
    }

    @GetMapping("/system/incidents/{id}/location")
    public ResponseEntity<?> incidentLocation(@PathVariable long id, HttpServletRequest request) {
        return readSystem(request, () -> adminFacade.incidentLocation(id));
    }

    @GetMapping("/token/sessions")
    public ResponseEntity<?> tokenSessions(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.tokenSessions());
    }

    @PatchMapping("/system/incidents/{id}/acknowledge")
    public ResponseEntity<?> acknowledgeIncident(@PathVariable Long id, HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.acknowledgeIncident(id));
    }

    @PatchMapping("/system/incidents/acknowledge-all")
    public ResponseEntity<?> acknowledgeAllIncidents(HttpServletRequest request) {
        return asAdmin(request, member -> adminFacade.acknowledgeAllIncidents());
    }

    @DeleteMapping("/chat/audio-call/{callId}")
    public ResponseEntity<?> forceEndCall(@PathVariable String callId, HttpServletRequest request) {
        return asAdmin(request, member -> audioCallFacade.forceEndAsAdmin(callId));
    }

    private ResponseEntity<?> asAdmin(HttpServletRequest request, Function<Member, ResponseEntity<?>> action) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }
        return action.apply(member);
    }

    // System details reject access without clearing the current context.
    private ResponseEntity<?> readSystem(HttpServletRequest request, Supplier<ResponseEntity<?>> action) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return commonFacade.wrongAccess();
        return action.get();
    }
}

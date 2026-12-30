package spring.study.admin.controller;

import spring.study.admin.config.AdminSessionCheck;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.facade.AdminAppealApiFacade;
import spring.study.admin.facade.AdminApiFacade;
import spring.study.admin.facade.AdminDashboardApiFacade;
import spring.study.admin.facade.AdminSystemApiFacade;
import spring.study.appeal.entity.AppealStatus;
import spring.study.chat.facade.AudioCallApiFacade;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.dto.ForbiddenChangeRequestDto;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.facade.ForbiddenApiFacade;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberWithdrawalApiFacade;
import spring.study.report.dto.ReportProcessRequestDto;
import spring.study.report.entity.ReportAction;
import spring.study.report.entity.ReportStatus;
import spring.study.report.facade.ReportApiFacade;

import java.util.function.Function;
import java.util.function.Supplier;

@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
@RestController
@RequestMapping("/api/admin")
public class AdminApiController {
    private final JwtManager jwtManager;
    private final CommonApiFacade commonApiFacade;
    private final AdminApiFacade adminApiFacade;
    private final AdminSystemApiFacade system;
    private final AdminAppealApiFacade appeals;
    private final AudioCallApiFacade audioCallApiFacade;
    private final MemberWithdrawalApiFacade withdrawal;
    private final ForbiddenApiFacade forbiddenApiFacade;
    private final ReportApiFacade reportApiFacade;
    private final AdminDashboardApiFacade dashboard;

    @PatchMapping("/member/permit")
    public ResponseEntity<?> memberPermit(@RequestBody MemberRequestDto requestDto) {
        return asAdmin(member -> adminApiFacade.memberPermit(requestDto));
    }

    @AdminSessionCheck.Required(recent = true)
    @PatchMapping("/member/deny")
    public ResponseEntity<?> memberDeny(@RequestBody MemberRequestDto requestDto) {
        return asAdmin(member -> adminApiFacade.memberDeny(requestDto));
    }

    @AdminSessionCheck.Required(recent = true)
    @DeleteMapping("/member/withdrawal")
    public ResponseEntity<?> memberWithdrawal(@RequestParam String email) {
        return asAdmin(member -> withdrawal.deleteMember(email));
    }

    @PostMapping("/forbidden/word/save")
    public ResponseEntity<?> forbiddenWordSave(@RequestBody ForbiddenRequestDto requestDto) {
        return asAdmin(member -> forbiddenApiFacade.wordSave(requestDto));
    }

    @PatchMapping("/forbidden/word/change/examine")
    public ResponseEntity<?> changeToExamine(@RequestBody ForbiddenChangeRequestDto requestDto) {
        return asAdmin(member -> forbiddenApiFacade.updateStatus(Status.EXAMINE, requestDto));
    }

    @PatchMapping("/forbidden/word/change/approval")
    public ResponseEntity<?> changeToApproval(@RequestBody ForbiddenChangeRequestDto requestDto) {
        return asAdmin(member -> forbiddenApiFacade.updateStatus(Status.APPROVAL, requestDto));
    }

    @GetMapping("/report")
    public ResponseEntity<?> findReports() {
        return asAdmin(member -> reportApiFacade.findAll(ReportStatus.PENDING, 0, 10));
    }

    @GetMapping("/report/pending")
    public ResponseEntity<?> findPendingReports() {
        return asAdmin(member -> reportApiFacade.findAllByStatus(ReportStatus.PENDING));
    }

    @GetMapping("/report/reviewing")
    public ResponseEntity<?> findReviewingReports() {
        return asAdmin(member -> reportApiFacade.findAllByStatus(ReportStatus.REVIEWING));
    }

    @GetMapping("/report/history")
    public ResponseEntity<?> findReportHistory(@RequestParam(required = false) ReportStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "10") int size) {
        return asAdmin(member -> reportApiFacade.findHistory(status, page, size));
    }

    @GetMapping("/report/{id}")
    public ResponseEntity<?> findReport(@PathVariable Long id) {
        return asAdmin(member -> reportApiFacade.findById(id));
    }

    @AdminSessionCheck.Required
    @PatchMapping("/report/{id}")
    public ResponseEntity<?> processReport(@PathVariable Long id, @Valid @RequestBody ReportProcessRequestDto requestDto,
                                           HttpServletRequest request) {
        return asAdmin(member -> {
            ReportAction action = requestDto.getAction();
            if ((action == ReportAction.TEMPORARY_SUSPEND || action == ReportAction.PERMANENT_BAN)
                    && !AdminSessionCheck.recent(request)) {
                return AdminSessionCheck.reloginRequired();
            }
            return reportApiFacade.process(id, requestDto, member);
        });
    }

    @GetMapping("/appeal")
    public ResponseEntity<?> findAppeals(@RequestParam(defaultValue = "PENDING") AppealStatus status,
                                         @RequestParam(defaultValue = "false") boolean history,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return asAdmin(member -> appeals.findAppeals(history ? null : status, page, size));
    }

    @PatchMapping("/appeal/{appealId}/unblock")
    public ResponseEntity<?> acceptAppealAndUnblock(@PathVariable Long appealId) {
        return asAdmin(member -> appeals.acceptAppeal(appealId));
    }

    @PatchMapping("/appeal/{appealId}/reject")
    public ResponseEntity<?> rejectAppeal(@PathVariable Long appealId) {
        return asAdmin(member -> appeals.rejectAppeal(appealId));
    }

    @GetMapping("/dashboard")
    public ResponseEntity<?> dashboard() {
        return readSystem(dashboard::dashboard);
    }

    @GetMapping("/member/online")
    public ResponseEntity<?> memberOnline() {
        return asAdmin(member -> adminApiFacade.memberOnline());
    }

    @GetMapping("/member/new")
    public ResponseEntity<?> newMember() {
        return asAdmin(member -> adminApiFacade.newMember());
    }

    @GetMapping("/board/new")
    public ResponseEntity<?> newBoard() {
        return asAdmin(member -> adminApiFacade.newBoard());
    }

    @GetMapping("/chat/rooms")
    public ResponseEntity<?> chatRooms(@RequestParam(required = false) Integer page,
                                       @RequestParam(defaultValue = "") String query) {
        Member member = jwtManager.requireMember();
        if (member.getRole() != Role.ADMIN) return ResponseEntity.status(403).build();
        if (page == null && query.isEmpty()) return adminApiFacade.chatRooms();
        return adminApiFacade.chatRooms(query, page == null ? 0 : page);
    }

    @GetMapping("/chat/active")
    public ResponseEntity<?> chattingActive() {
        return asAdmin(member -> adminApiFacade.chattingActive());
    }

    @GetMapping("/system/status")
    public ResponseEntity<?> systemStatus() {
        return asAdmin(member -> system.systemStatus());
    }

    @GetMapping("/system/performance")
    public ResponseEntity<?> performance(@RequestParam(required = false) Long since) {
        return readSystem(() -> system.performance(since));
    }

    @GetMapping("/redis/overview")
    public ResponseEntity<?> redisOverview(@RequestParam(defaultValue = "SERVICE") RedisOverview.Target target) {
        return readSystem(() -> system.redisOverview(target));
    }

    @GetMapping("/system/processes")
    public ResponseEntity<?> systemProcesses(@RequestParam(defaultValue = "memory") String sort) {
        return readSystem(() -> system.systemProcesses(sort));
    }

    @GetMapping("/system/disk")
    public ResponseEntity<?> systemDisk(
            @RequestParam(defaultValue = "project") String root,
            @RequestParam(defaultValue = "") String path,
            @RequestParam(defaultValue = "0") int page) {
        return readSystem(() -> system.systemDisk(root, path, page));
    }

    @GetMapping("/system/incidents")
    public ResponseEntity<?> systemIncidents() {
        return asAdmin(member -> adminApiFacade.systemIncidents());
    }

    @GetMapping("/system/incidents/{id}/location")
    public ResponseEntity<?> incidentLocation(@PathVariable long id) {
        return readSystem(() -> {
            log.info("Admin privacy access action=incident-location adminId={} incidentId={}",
                    jwtManager.requireMember().getId(), id);
            return adminApiFacade.incidentLocation(id);
        });
    }

    @GetMapping("/token/sessions")
    public ResponseEntity<?> tokenSessions() {
        return asAdmin(member -> adminApiFacade.tokenSessions());
    }

    @PatchMapping("/system/incidents/{id}/acknowledge")
    public ResponseEntity<?> acknowledgeIncident(@PathVariable Long id) {
        return asAdmin(member -> adminApiFacade.acknowledgeIncident(id));
    }

    @PatchMapping("/system/incidents/acknowledge-all")
    public ResponseEntity<?> acknowledgeAllIncidents() {
        return asAdmin(member -> adminApiFacade.acknowledgeAllIncidents());
    }

    @DeleteMapping("/chat/audio-call/{callId}")
    public ResponseEntity<?> forceEndCall(@PathVariable String callId) {
        return asAdmin(member -> audioCallApiFacade.forceEndAsAdmin(callId));
    }

    private ResponseEntity<?> asAdmin(Function<Member, ResponseEntity<?>> action) {
        Member member = jwtManager.requireMember();
        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout();
            return commonApiFacade.wrongAccess();
        }
        return action.apply(member);
    }

    // System details reject access without clearing the current context.
    private ResponseEntity<?> readSystem(Supplier<ResponseEntity<?>> action) {
        Member member = jwtManager.requireMember();
        if (member.getRole() != Role.ADMIN) return commonApiFacade.wrongAccess();
        return action.get();
    }
}

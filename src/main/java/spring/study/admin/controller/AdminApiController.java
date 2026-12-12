package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.admin.facade.AdminFacade;
import spring.study.admin.facade.AdminAppealFacade;
import spring.study.chat.facade.AudioCallFacade;
import spring.study.appeal.entity.AppealStatus;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.dto.ForbiddenChangeRequestDto;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.facade.ForbiddenFacade;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberFacade;
import spring.study.report.dto.ReportProcessRequestDto;
import spring.study.report.entity.ReportStatus;
import spring.study.report.facade.ReportFacade;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin")
@Slf4j
public class AdminApiController {
    private final JwtManager jwtManager;
    private final CommonFacade commonFacade;
    private final AdminFacade adminFacade;
    private final AdminAppealFacade appeals;
    private final AudioCallFacade audioCallFacade;
    private final MemberFacade memberFacade;
    private final ForbiddenFacade forbiddenFacade;
    private final ReportFacade reportFacade;

    @PatchMapping("/member/permit")
    public ResponseEntity<?> memberPermit (@RequestBody MemberRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.memberPermit(requestDto);
    }

    @PatchMapping("/member/deny")
    public ResponseEntity<?> memberDeny (@RequestBody MemberRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.memberDeny(requestDto);
    }

    @DeleteMapping("/member/withdrawal")
    public ResponseEntity<?> memberWithdrawal (@RequestParam String email, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return memberFacade.deleteMember(email);
    }

    @PostMapping("/forbidden/word/save")
    public ResponseEntity<?> forbiddenWordSave (@RequestBody ForbiddenRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return forbiddenFacade.wordSave(requestDto);
    }

    @PatchMapping("/forbidden/word/change/examine")
    public ResponseEntity<?> changeToExamine(@RequestBody ForbiddenChangeRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return forbiddenFacade.updateStatus(Status.EXAMINE, requestDto);
    }

    @PatchMapping("/forbidden/word/change/approval")
    public ResponseEntity<?> changeToApproval(@RequestBody ForbiddenChangeRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return forbiddenFacade.updateStatus(Status.APPROVAL, requestDto);
    }

    @GetMapping("/report")
    public ResponseEntity<?> findReports(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.findAll(ReportStatus.PENDING, 0, 10);
    }

    @GetMapping("/report/pending")
    public ResponseEntity<?> findPendingReports(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.findAllByStatus(ReportStatus.PENDING);
    }

    @GetMapping("/report/reviewing")
    public ResponseEntity<?> findReviewingReports(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.findAllByStatus(ReportStatus.REVIEWING);
    }

    @GetMapping("/report/history")
    public ResponseEntity<?> findReportHistory(@RequestParam(required = false) ReportStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "10") int size, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.findHistory(status, page, size);
    }

    @GetMapping("/report/{id}")
    public ResponseEntity<?> findReport(@PathVariable Long id, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.findById(id);
    }

    @PatchMapping("/report/{id}")
    public ResponseEntity<?> processReport(@PathVariable Long id, @Valid @RequestBody ReportProcessRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return reportFacade.process(id, requestDto, member);
    }

    @GetMapping("/appeal")
    public ResponseEntity<?> findAppeals(@RequestParam(defaultValue = "PENDING") AppealStatus status,
                                         @RequestParam(defaultValue = "false") boolean history,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return appeals.findAppeals(history ? null : status, page, size);
    }

    @PatchMapping("/appeal/{appealId}/unblock")
    public ResponseEntity<?> acceptAppealAndUnblock(@PathVariable Long appealId, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return appeals.acceptAppeal(appealId);
    }

    @PatchMapping("/appeal/{appealId}/reject")
    public ResponseEntity<?> rejectAppeal(@PathVariable Long appealId, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return appeals.rejectAppeal(appealId);
    }

    @GetMapping("/member/online")
    public ResponseEntity<?> memberOnline(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.memberOnline();
    }

    @GetMapping("/member/new")
    public ResponseEntity<?> newMember(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.newMember();
    }

    @GetMapping("/board/new")
    public ResponseEntity<?> newBoard(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.newBoard();
    }

    @GetMapping("/chat/rooms")
    public ResponseEntity<?> chatRooms(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return ResponseEntity.status(403).build();
        return adminFacade.chatRooms();
    }

    @GetMapping("/chat/active")
    public ResponseEntity<?> chattingActive(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.chattingActive();
    }

    @GetMapping("/system/status")
    public ResponseEntity<?> systemStatus(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.systemStatus();
    }

    @GetMapping("/system/processes")
    public ResponseEntity<?> systemProcesses(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return commonFacade.wrongAccess();
        return adminFacade.systemProcesses();
    }

    @GetMapping("/system/disk")
    public ResponseEntity<?> systemDisk(@RequestParam(defaultValue = "project") String root,
                                        @RequestParam(defaultValue = "") String path,
                                        @RequestParam(defaultValue = "0") int page,
                                        HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return commonFacade.wrongAccess();
        return adminFacade.systemDisk(root, path, page);
    }

    @GetMapping("/system/incidents")
    public ResponseEntity<?> systemIncidents(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.systemIncidents();
    }

    @GetMapping("/system/incidents/{id}/location")
    public ResponseEntity<?> incidentLocation(@PathVariable long id, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();
        if (member.getRole() != Role.ADMIN) return commonFacade.wrongAccess();
        return adminFacade.incidentLocation(id);
    }

    @GetMapping("/token/sessions")
    public ResponseEntity<?> tokenSessions(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.tokenSessions();
    }

    @PatchMapping("/system/incidents/{id}/acknowledge")
    public ResponseEntity<?> acknowledgeIncident(@PathVariable Long id, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.acknowledgeIncident(id);
    }

    @PatchMapping("/system/incidents/acknowledge-all")
    public ResponseEntity<?> acknowledgeAllIncidents(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return adminFacade.acknowledgeAllIncidents();
    }

    @DeleteMapping("/chat/audio-call/{callId}")
    public ResponseEntity<?> forceEndCall(@PathVariable String callId, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return commonFacade.wrongAccess();
        }

        return audioCallFacade.forceEndAsAdmin(callId);
    }
}

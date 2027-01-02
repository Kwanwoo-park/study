package spring.study.report.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.component.BoardCleanup;
import spring.study.board.service.BoardService;
import spring.study.chat.component.ChatMessageUpdates;
import spring.study.chat.service.ChatMessageService;
import spring.study.comment.service.CommentService;
import spring.study.common.web.ApiResponses;
import spring.study.common.web.RequestChecks;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.reply.service.ReplyService;
import spring.study.report.dto.ReportProcessRequestDto;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.dto.ReportResponseDto;
import spring.study.report.entity.Report;
import spring.study.report.entity.ReportAction;
import spring.study.report.entity.ReportStatus;
import spring.study.report.entity.ReportTargetType;
import spring.study.report.service.ReportService;
import spring.study.sanction.service.MemberSanctionService;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ReportApiFacade {
    private static final DateTimeFormatter SANCTION_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final ReportService reportService;
    private final MemberService memberService;
    private final BoardService boardService;
    private final CommentService commentService;
    private final ChatMessageService chatMessageService;
    private final MemberSanctionService sanctions;
    private final NotificationService notificationService;
    private final ForbiddenService forbiddenService;
    private final jakarta.persistence.EntityManager em;
    private final BoardCleanup boardCleanup;
    private final ReplyService replies;
    private final ChatMessageUpdates chatUpdates;

    @Transactional
    public ResponseEntity<?> create(ReportRequestDto requestDto, Member reporter) {
        if (requestDto.getTargetType() == ReportTargetType.FORBIDDEN_WORD) {
            requestDto.setTargetId(forbiddenService.checkRequestedWord(requestDto.getTargetId()));
        }
        if (requestDto.getTargetType() == ReportTargetType.TEMPLATE) {
            // Bind a report to the edition the reporter actually saw, even if the seller edits it later.
            String link = requestDto.getTargetId();
            Object[] edition = em.createQuery("""
                    select t.id,t.versionKey,t.title from PlanTemplate t
                    where t.shareKey=:link and t.price>0 and t.owner<>:me
                    """,Object[].class).setParameter("link",link).setParameter("me",reporter).getSingleResultOrNull();
            if (edition == null) edition = em.createQuery("""
                    select p.sourceId,p.versionKey,p.title from TemplatePurchase p
                    where p.edition=:link and p.buyer=:me and p.sourceId is not null
                    """,Object[].class).setParameter("link",link).setParameter("me",reporter).getSingleResultOrNull();
            if (edition == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"신고할 템플릿이 없어요.");
            requestDto.setTargetId(edition[0]+":"+edition[1]);
            requestDto.setSnapshot("템플릿 · "+edition[2]+"\n"+java.util.Objects.toString(requestDto.getSnapshot(),""));
        }
        Report report = reportService.create(requestDto, reporter);
        notifyAdministrators(report);

        return reportResponse(new ReportResponseDto(report));
    }

    public ResponseEntity<?> findByReporter(Member reporter, int page, int size) {
        return pageResponse(reportService.findByReporter(reporter, page, size));
    }

    public ResponseEntity<?> findAll(ReportStatus status, int page, int size) {
        return pageResponse(reportService.findAll(status, page, size));
    }

    public ResponseEntity<?> findAllByStatus(ReportStatus status) {
        return listResponse(reportService.findAllByStatus(status));
    }

    public ResponseEntity<?> findHistory(ReportStatus status, int page, int size) {
        return pageResponse(reportService.findHistory(status, page, size));
    }

    public ResponseEntity<?> findById(Long id) {
        return reportResponse(reportService.findById(id));
    }

    @Transactional
    public ResponseEntity<?> process(Long id, ReportProcessRequestDto requestDto, Member admin) {
        Report report = reportService.process(id, requestDto);
        if (report.getAction() == ReportAction.CONTENT_DELETE) {
            deleteReportedContent(report, admin);
        } else if (report.getAction() == ReportAction.REGISTER_WORD) {
            forbiddenService.register(report.getTargetId(), requestDto.getRisk());
        } else if (requestDto.getStatus() == ReportStatus.RESOLVED && isMemberSanction(requestDto.getAction())) {
            Member target = resolveTargetMember(report);
            sanctions.apply(report, requestDto, admin, target);
            if (requestDto.getAction() != ReportAction.WARNING) {
                notificationService.createNotification(target, sanctionMessage(requestDto), Group.ADMIN);
            }
        }
        return reportResponse(new ReportResponseDto(report));
    }

    private void deleteReportedContent(Report report, Member admin) {
        if (admin == null || admin.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자만 신고된 콘텐츠를 삭제할 수 있습니다");
        }
        // Resolve only the target on the locked report. Any failure rolls back the decision too.
        String id = report.getTargetId();
        switch (report.getTargetType()) {
            case BOARD -> {
                var board = boardService.findById(contentId(id));
                boardCleanup.removeDependencies(board);
                boardService.deletePermanently(board);
            }
            case COMMENT -> {
                var comment = commentService.findById(contentId(id));
                replies.deleteByComments(List.of(comment));
                commentService.deleteById(comment.getId());
            }
            case CHAT_MESSAGE -> chatUpdates.deleteForAll(chatMessageService.findById(id), admin);
            case TEMPLATE -> {
                String[] target = id.split(":", 2);
                if (target.length != 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "템플릿 버전이 없습니다");
                int updated = em.createQuery("""
                        update PlanTemplate t set t.shareKey=null,t.price=0,t.paused=false,t.preview=null,
                            t.payoutAccount=null,t.revision=t.revision+1
                        where t.id=:id and t.versionKey=:version
                        """).setParameter("id", contentId(target[0])).setParameter("version", target[1]).executeUpdate();
                if (updated != 1) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "신고된 템플릿 버전이 변경되었거나 삭제되어 신고를 완료하지 않았습니다");
                }
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "삭제할 수 없는 신고 대상입니다");
        }
    }

    private long contentId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // A malformed legacy target must not close the report.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "신고 대상 식별자가 올바르지 않습니다");
    }

    public ResponseEntity<?> cancel(Long id, Member reporter) {
        return reportResponse(reportService.cancel(id, reporter));
    }

    private ResponseEntity<?> reportResponse(ReportResponseDto report) {
        return ApiResponses.ok(Map.of(
                "result", report.getId(),
                "report", report
        ));
    }

    private ResponseEntity<?> pageResponse(Page<ReportResponseDto> reports) {
        return ApiResponses.page(reports, Map.of(
                "result", reports.getTotalElements(),
                "size", reports.getSize()
        ));
    }

    private ResponseEntity<?> listResponse(List<ReportResponseDto> reports) {
        return ApiResponses.ok(Map.of(
                "result", reports.size(),
                "list", reports
        ));
    }

    private void notifyAdministrators(Report report) {
        String subject = switch (report.getTargetType()) {
            case MEMBER -> "회원 신고가";
            case BOARD -> "게시글 신고가";
            case TEMPLATE -> "템플릿 신고가";
            case COMMENT -> "댓글 신고가";
            case CHAT_MESSAGE -> "채팅 메시지 신고가";
            case FORBIDDEN_WORD -> "금칙어 신청이";
        };
        String message = "새 " + subject + " 접수되었습니다. 신고자: " + report.getReporter().displayName();
        String url = "/admin/report?reportId=" + report.getId();

        memberService.findAdministrators().forEach(admin ->
                notificationService.createNotification(admin, message, Group.ADMIN, url)
        );
    }

    private boolean isMemberSanction(ReportAction action) {
        return action == ReportAction.WARNING
                || action == ReportAction.TEMPORARY_SUSPEND
                || action == ReportAction.PERMANENT_BAN;
    }

    private String sanctionMessage(ReportProcessRequestDto requestDto) {
        String startedAt = LocalDateTime.now().format(SANCTION_DATE_FORMAT);
        String sanctionPeriod = requestDto.getAction() == ReportAction.TEMPORARY_SUSPEND
                ? startedAt + " ~ " + requestDto.getSuspendedUntil().format(SANCTION_DATE_FORMAT)
                : startedAt + " (영구)";
        String reason = requestDto.getReportMemo() == null || requestDto.getReportMemo().isBlank()
                ? "신고 처리에 따른 제재"
                : requestDto.getReportMemo().trim();

        return "금지일자: " + sanctionPeriod + " / 사유: " + reason;
    }

    private Member resolveTargetMember(Report report) {
        try {
            return switch (report.getTargetType()) {
                case FORBIDDEN_WORD -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "금칙어 신청에는 회원 제재를 적용할 수 없습니다");
                case MEMBER -> reportedMember(report.getTargetId());
                case TEMPLATE -> RequestChecks.found(em.createQuery(
                        "select t.owner from PlanTemplate t where t.id=:id", Member.class)
                        .setParameter("id",Long.valueOf(report.getTargetId().split(":",2)[0])).getSingleResultOrNull());
                case BOARD -> boardService.findById(Long.valueOf(report.getTargetId())).getMember();
                case COMMENT -> commentService.findById(Long.valueOf(report.getTargetId())).getMember();
                case CHAT_MESSAGE -> chatMessageService.findById(report.getTargetId()).getMember();
            };
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "신고 대상 식별자가 올바르지 않습니다");
        }
    }

    private Member reportedMember(String targetId) {
        if (targetId.matches("[0-9]+")) return memberService.findById(Long.valueOf(targetId));
        return memberService.findMember(targetId);
    }
}

package spring.study.admin.facade;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.component.ServiceReview;
import spring.study.admin.dto.SystemIncidentResponseDto;
import spring.study.admin.entity.BlockedIp;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.AccountFlowService;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.admin.service.LoginMonitor;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.dto.PageView;
import spring.study.common.web.ApiResponses;
import spring.study.forbidden.dto.ForbiddenResponseDto;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.mail.service.SecurityMailQueue;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.service.MemberService;

@Service
@RequiredArgsConstructor
public class MobileAdminApiFacade {
    private final MemberService members;
    private final ForbiddenService words;
    private final SystemIncidentService incidents;
    private final AccountFlowService flow;
    private final IpBlockService blocks;
    private final EmailVerificationService emails;
    private final ServiceReview review;
    private final LoginMonitor logins;
    private final SecurityMailQueue notices;

    public ResponseEntity<?> loginSecurity() {
        LoginMonitor.Snapshot stats = logins.snapshot();
        return ApiResponses.ok(Map.of("stats", stats, "ignoredHeaderRate", stats.ignoredHeaderRate(),
                "failedMail", notices.failedCount()));
    }

    public ResponseEntity<?> overview() {
        return ApiResponses.object(review.overview());
    }

    public ResponseEntity<?> members(int page) {
        PageView<MemberResponseDto> rows = members.findAll(Math.max(0, page), 20);
        return ApiResponses.ok(Map.of("list", rows.list(), "totalPages", rows.totalPage()));
    }

    public ResponseEntity<?> words() {
        return ApiResponses.ok(Map.of("list", words.findAll().stream().map(ForbiddenResponseDto::new).toList()));
    }

    public ResponseEntity<?> history(Long id, int page, String status) {
        HttpStatus.Series series = SystemIncidentService.statusSeries(status);
        Page<SystemIncident> rows = id == null ? incidents.findHistory(page, series) : incidents.findOne(id);
        return ApiResponses.ok(Map.of("totalPages", rows.getTotalPages(), "list",
                rows.map(row -> new SystemIncidentResponseDto(row, null)).getContent()));
    }

    public ResponseEntity<?> transactions(int page, int days, AccountTransactionType type) {
        int range = days == 0 || days == 30 || days == 90 ? days : 7;
        AccountFlowService.Report data = flow.report(range, type, page);
        return ApiResponses.ok(Map.of("totals", data.totals(), "list", data.rows().getContent(),
                "totalPages", data.rows().getTotalPages()));
    }

    private record BlockedEmail(String email, Instant blockedAt) {}

    private record PreviousBlock(String ipAddress, LocalDateTime blockedAt, String rule,
                                 Integer firstErrorStatus, String firstErrorPath, Integer httpStatus, String requestPath) {
        static PreviousBlock from(BlockedIp row) {
            boolean showErrors = row.getFirstErrorAt() != null;
            return new PreviousBlock(row.getIpAddress(), row.getBlockedAt(), row.getRule(),
                    showErrors ? row.getFirstErrorStatus() : null, showErrors ? row.getFirstErrorPath() : null,
                    showErrors ? row.getHttpStatus() : null, showErrors ? row.getRequestPath() : null);
        }
    }

    public ResponseEntity<?> blocks(String token, IpBlockClientAddress.Connection connection) {
        return ApiResponses.ok(Map.of("token", token, "list", blocks.list(), "connection", connection,
                "previousBlocks", blocks.previousAutomaticBlocks().stream().map(PreviousBlock::from).toList(),
                "emailBlocks", emails.listBlockedEmails().stream()
                        .map(row -> new BlockedEmail(row.getBlockedEmail(), row.getBlockedAt())).toList()));
    }
}

package spring.study.admin.facade;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import spring.study.account.entity.AccountTransactionType;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import spring.study.admin.dto.SystemIncidentResponseDto;
import spring.study.admin.service.AccountFlowService;
import spring.study.admin.service.IpBlockService;
import spring.study.admin.service.SystemIncidentService;
import spring.study.forbidden.dto.ForbiddenResponseDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.service.MemberService;

@Service
@RequiredArgsConstructor
public class MobileAdminFacade {
    private final MemberService members;
    private final ForbiddenService words;
    private final SystemIncidentService incidents;
    private final AccountFlowService flow;
    private final IpBlockService blocks;
    private final EmailVerificationService emails;

    public Map<String, ?> members(int page) {
        var rows = members.findAll(Math.max(0, page), 20);
        return Map.of("list", rows.list(), "totalPages", rows.totalPage());
    }

    public Map<String, ?> words() {
        return Map.of("list", words.findAll().stream().map(ForbiddenResponseDto::new).toList());
    }

    public Map<String, ?> proposals() {
        return Map.of("list", words.findByStatusNot(Status.APPROVAL));
    }

    public Map<String, ?> history(Long id, int page, String status) {
        HttpStatus.Series series = switch (status) {
            case "4xx" -> HttpStatus.Series.CLIENT_ERROR;
            case "5xx" -> HttpStatus.Series.SERVER_ERROR;
            default -> null;
        };
        var rows = id == null ? incidents.findHistory(page, series) : incidents.findOne(id);
        return Map.of("totalPages", rows.getTotalPages(), "list",
                rows.map(row -> new SystemIncidentResponseDto(row, null)).getContent());
    }

    public Map<String, ?> transactions(int page, int days, AccountTransactionType type) {
        int range = days == 0 || days == 30 || days == 90 ? days : 7;
        var data = flow.report(range, type, page);
        return Map.of("totals", data.totals(), "list", data.rows().getContent(),
                "totalPages", data.rows().getTotalPages());
    }

    private record BlockedEmail(String email, Instant blockedAt) {}

    public Map<String, ?> blocks(String token) {
        return Map.of("token", token, "list", blocks.list(),
                "emailBlocks", emails.listBlockedEmails().stream()
                        .map(row -> new BlockedEmail(row.getBlockedEmail(), row.getBlockedAt())).toList());
    }
}

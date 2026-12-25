package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.AccountFlowService;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.service.IpLocationService;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.Arrays;
import java.util.function.Function;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminViewFacade {
    private final MemberService memberService;
    private final JwtManager jwtManager;
    private final ForbiddenService forbiddenService;
    private final SystemIncidentService incidents;
    private final DeploymentMetadata deploymentMetadata;
    private final AccountFlowService flow;
    private final IpLocationService ipLocations;

    public String accountTransactions(Model model, int days, String type, int page) {
        int period = days == 0 || days == 30 || days == 90 ? days : 7;
        AccountTransactionType[] types = AccountTransactionType.values();
        AccountTransactionType selected = Arrays.stream(types).filter(candidate -> candidate.name().equals(type))
                .findFirst().orElse(null);
        model.addAttribute("report", flow.report(period, selected, page));
        model.addAttribute("days", period);
        model.addAttribute("types", types);
        model.addAttribute("selectedType", selected == null ? "" : selected.name());
        return "admin/account_transactions";
    }

    public String accessDenied() {
        return "error/404";
    }

    public String admin() {
        return asAdmin("/admin/administrator", ignored -> "admin/administrator");
    }

    public String incident(Model model, long id) {
        return incidentPage(model, "all", incidents.findOne(id));
    }

    public String systemIncidentHistory(Model model, int page, String status) {
        HttpStatus.Series series = switch (status) {
            case "4xx" -> HttpStatus.Series.CLIENT_ERROR;
            case "5xx" -> HttpStatus.Series.SERVER_ERROR;
            default -> null;
        };
        return incidentPage(model, series == null ? "all" : status, incidents.findHistory(page, series));
    }

    private String incidentPage(Model model, String status, Page<SystemIncident> page) {
        model.addAttribute("incidentStatus", status);
        model.addAttribute("incidents", page);
        var groups = new java.util.HashMap<String, Integer>();
        var masked = new java.util.HashMap<String, String>();
        for (var incident : page) {
            String ip = incident.getRequestIp();
            if (ip == null) continue;
            groups.putIfAbsent(ip, groups.size());
            masked.put(ip, spring.study.common.component.PrivacyMask.ip(ip));
        }
        model.addAttribute("incidentLookup", ipLocations.externalEnabled());
        model.addAttribute("incidentGroups", groups);
        model.addAttribute("maskedAddresses", masked);
        model.addAttribute("incidentLocations", ipLocations.cachedLocations(
                page.stream().map(SystemIncident::getRequestIp).toList()));
        model.addAttribute("pendingCount", incidents.countUnacknowledged());
        model.addAttribute("startedAt", deploymentMetadata.snapshot().startedAt());
        return "admin/system_incidents";
    }

    public String memberCheck(Model model, Integer page, Integer size) {
        return asAdmin("/admin/memberCheck", ignored -> {
            model.addAttribute("member", memberService.findAll(page, size));
            return "admin/member_check";
        });
    }

    public String memberDetail(Model model, MemberRequestDto requestDto) {
        return asAdmin("/admin/member/detail", ignored -> {
            model.addAttribute("member", memberService.findMember(requestDto.getEmail()));
            return "admin/update_member";
        });
    }

    public String forbiddenWordList(Model model) {
        return asAdmin("/admin/forbidden/word/list", ignored -> {
            var words = forbiddenService.findAll();
            model.addAttribute("list", words);
            model.addAttribute("hasPreviousRequests", words.stream().anyMatch(word -> word.getStatus() != Status.APPROVAL));
            return "admin/forbidden_word_list";
        });
    }

    public String reportList(Model model) {
        return asAdmin("/admin/report", member -> {
            MemberNavigation.addTo(model, member);
            return "admin/report_apply";
        });
    }

    public String reportProcessList() {
        return asAdmin("/admin/report/process", ignored -> "admin/report_process");
    }

    public String reportHistory() {
        return asAdmin("/admin/report/history", ignored -> "admin/report_history");
    }

    public String appealList(Model model) {
        return asAdmin("/admin/appeal", member -> {
            MemberNavigation.addTo(model, member);
            return "admin/appeal_list";
        });
    }

    public String page() {
        return "admin/files";
    }

    private String asAdmin(String path, Function<Member, String> render) {
        Member viewer = jwtManager.getLoginMember();
        if (viewer == null) return "redirect:/member/login?error=true&exception=Not Found&url=" + path;
        if (viewer.getRole() != Role.ADMIN) {
            jwtManager.logout();
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }
        return render.apply(viewer);
    }
}

package spring.study.admin.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.service.SystemIncidentService;
import spring.study.admin.service.AccountFlowService;
import spring.study.account.entity.AccountTransactionType;
import java.util.Arrays;
import spring.study.common.service.JwtManager;
import spring.study.member.dto.MemberRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.service.MemberService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public String admin(HttpServletRequest request){
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/administrator";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        return "admin/administrator";
    }

    public String incident(Model model, long id) {
        model.addAttribute("incidentStatus", "all");
        model.addAttribute("incidents", incidents.findOne(id));
        model.addAttribute("pendingCount", incidents.countUnacknowledged());
        return "admin/system_incidents";
    }

    public String systemIncidentHistory(Model model, int page, String status) {
        HttpStatus.Series series = switch (status) {
            case "4xx" -> HttpStatus.Series.CLIENT_ERROR;
            case "5xx" -> HttpStatus.Series.SERVER_ERROR;
            default -> null;
        };
        model.addAttribute("incidentStatus", series == null ? "all" : status);
        model.addAttribute("incidents", incidents.findHistory(page, series));
        model.addAttribute("pendingCount", incidents.countUnacknowledged());
        model.addAttribute("startedAt", deploymentMetadata.snapshot().startedAt());
        return "admin/system_incidents";
    }

    public String member_check(Model model, HttpServletRequest request, Integer page, Integer size){
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/memberCheck";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("member", memberService.findAll(page, size));

        return "admin/member_check";
    }

    public String memberDetail(Model model, MemberRequestDto requestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/member/detail";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("member", memberService.findMember(requestDto.getEmail()));

        return "admin/update_member";
    }

    public String forbiddenWordList(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/forbidden/word/list";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("list", forbiddenService.findAll());

        return "admin/forbidden_word_list";
    }

    public String forbiddenWordRequests(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/forbidden/word/apply";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("list", forbiddenService.findByStatusNot(Status.APPROVAL));

        return "admin/forbidden_word_apply";
    }

    public String reportList(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/report";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("email", member.getEmail());
        model.addAttribute("profile", member.getProfile());

        return "admin/report_apply";
    }

    public String reportProcessList(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/report/process";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        return "admin/report_process";
    }

    public String reportHistory(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/report/history";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        return "admin/report_history";
    }

    public String appealList(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return "redirect:/member/login?error=true&exception=Not Found&url=/admin/appeal";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("email", member.getEmail());
        model.addAttribute("profile", member.getProfile());

        return "admin/appeal_list";
    }

    public String page() {
        return "admin/files";
    }
}

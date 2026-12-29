package spring.study.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.config.AdminSessionCheck;
import spring.study.admin.facade.MobileAdminApiFacade;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.member.entity.Member;
import spring.study.report.facade.BugReportApiFacade;

/** Read models for screens otherwise rendered by Thymeleaf. Writes stay on the original controllers. */
@RestController
@RequestMapping(value = "/admin", params = "native=1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Slf4j
public class MobileAdminController {
    private final MobileAdminApiFacade mobile;
    private final BugReportApiFacade bugs;
    private final IpBlockClientAddress clientAddress;

    @AdminSessionCheck.Required
    @GetMapping("/login-security")
    public ResponseEntity<?> loginSecurity() {
        return mobile.loginSecurity();
    }

    @GetMapping("/memberCheck")
    public ResponseEntity<?> members(@RequestParam(defaultValue = "0") int page) {
        return mobile.members(page);
    }

    @GetMapping("/forbidden/word/list")
    public ResponseEntity<?> words() {
        return mobile.words();
    }

    @GetMapping("/system/incidents")
    public ResponseEntity<?> history(@RequestParam(required = false) Long id,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "all") String status) {
        return mobile.history(id, page, status);
    }

    @GetMapping("/account/transactions")
    public ResponseEntity<?> transactions(@RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "7") int days,
                                          @RequestParam(required = false) AccountTransactionType type) {
        return mobile.transactions(page, days, type);
    }

    @GetMapping("/report/bugs")
    public ResponseEntity<?> bugs(@RequestParam(defaultValue = "0") int page, CsrfToken csrf) {
        return bugs.page(page, csrf.getToken());
    }

    @GetMapping("/ip-blocks")
    public ResponseEntity<?> blocks(CsrfToken csrf, HttpServletRequest request) {
        if (request.getUserPrincipal() instanceof Authentication auth && auth.getPrincipal() instanceof Member viewer) {
            log.info("Admin privacy access action=connection-and-block-list adminId={}", viewer.getId());
        }
        return mobile.blocks(csrf.getToken(), clientAddress.connection(request));
    }

    @GetMapping("/service-review")
    public ResponseEntity<?> review() {
        return mobile.overview();
    }
}

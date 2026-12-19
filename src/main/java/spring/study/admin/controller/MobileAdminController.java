package spring.study.admin.controller;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.facade.MobileAdminFacade;
import spring.study.admin.facade.ServiceReviewFacade;
import spring.study.report.facade.BugReportFacade;

/** Read models for screens otherwise rendered by Thymeleaf. Writes stay on the original controllers. */
@RestController
@RequestMapping(value = "/admin", params = "native=1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class MobileAdminController {
    private final MobileAdminFacade mobile;
    private final BugReportFacade bugs;
    private final ServiceReviewFacade review;

    private ResponseEntity<?> view(Object body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @GetMapping("/memberCheck")
    public ResponseEntity<?> members(@RequestParam(defaultValue = "0") int page) {
        return view(mobile.members(page));
    }

    @GetMapping("/forbidden/word/list")
    public ResponseEntity<?> words() {
        return view(mobile.words());
    }

    @GetMapping("/forbidden/word/apply")
    public ResponseEntity<?> proposals() {
        return view(mobile.proposals());
    }

    @GetMapping("/system/incidents")
    public ResponseEntity<?> history(@RequestParam(required = false) Long id,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "all") String status) {
        return view(mobile.history(id, page, status));
    }

    @GetMapping("/account/transactions")
    public ResponseEntity<?> transactions(@RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "7") int days,
                                          @RequestParam(required = false) AccountTransactionType type) {
        return view(mobile.transactions(page, days, type));
    }

    @GetMapping("/report/bugs")
    public ResponseEntity<?> bugs(@RequestParam(defaultValue = "0") int page, CsrfToken csrf) {
        var rows = bugs.list(page);
        var history = bugs.history(rows.stream().map(row -> row.id()).toList());
        return view(Map.of("token", csrf.getToken(), "totalPages", rows.getTotalPages(),
                "list", rows.stream().map(row -> Map.of("id", row.id(), "report", row,
                        "history", history.getOrDefault(row.id(), List.of()))).toList()));
    }

    @GetMapping("/ip-blocks")
    public ResponseEntity<?> blocks(CsrfToken csrf) {
        return view(mobile.blocks(csrf.getToken()));
    }

    @GetMapping("/service-review")
    public ResponseEntity<?> review() {
        var model = new ExtendedModelMap();
        review.overview(model);
        return view(model.asMap());
    }
}

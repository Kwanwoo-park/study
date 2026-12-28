package spring.study.report.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.facade.ReportApiFacade;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/report")
public class ReportApiController {
    private final ReportApiFacade reportApiFacade;
    private final JwtManager jwtManager;

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody ReportRequestDto requestDto) {
        Member member = jwtManager.requireMember();
        return reportApiFacade.create(requestDto, member);
    }

    @GetMapping("/my")
    public ResponseEntity<?> findMyReports(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Member member = jwtManager.requireMember();
        return reportApiFacade.findByReporter(member, page, size);
    }

    @PatchMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return reportApiFacade.cancel(id, member);
    }
}

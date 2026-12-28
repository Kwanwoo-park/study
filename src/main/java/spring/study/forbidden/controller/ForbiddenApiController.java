package spring.study.forbidden.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.member.entity.Member;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.entity.ReportReason;
import spring.study.report.entity.ReportTargetType;
import spring.study.report.facade.ReportApiFacade;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/forbidden/word")
public class ForbiddenApiController {
    private final JwtManager jwtManager;
    private final ReportApiFacade reportApiFacade;

    // Older mobile clients submit a word without a report reason.
    @PostMapping("/apply")
    public ResponseEntity<?> forbiddenWordApply(@RequestBody ForbiddenRequestDto requestDto) {
        Member member = jwtManager.requireMember();
        ReportRequestDto report = new ReportRequestDto();
        report.setTargetType(ReportTargetType.FORBIDDEN_WORD);
        report.setTargetId(requestDto.getWord());
        report.setReason(ReportReason.ETC);
        report.setReasonDetail("금칙어 등록 요청");
        report.setDescription("기존 신청 화면에서 접수된 금칙어입니다.");
        return reportApiFacade.create(report, member);
    }
}

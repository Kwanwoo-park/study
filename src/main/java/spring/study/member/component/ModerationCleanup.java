package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import spring.study.appeal.service.AppealService;
import spring.study.member.entity.Member;
import spring.study.report.service.ReportService;
import spring.study.sanction.service.MemberSanctionService;

@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class ModerationCleanup {
    private final AppealService appealService;
    private final MemberSanctionService sanctions;
    private final ReportService reportService;

    public void removeModerationHistory(Member member) {
        appealService.detachSanctions(member);
        appealService.deleteByMember(member);
        sanctions.deleteRelatedSanctions(member);
        reportService.deleteByReporter(member);
    }
}

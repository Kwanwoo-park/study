package spring.study.report.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.report.dto.BugReportItem;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.entity.BugReport;
import spring.study.report.repository.BugReportRepository;

@Service
@RequiredArgsConstructor
public class BugReportService {
    private static final int PAGE_SIZE = 20;
    private final BugReportRepository reports;

    @Transactional
    public Long submit(Member reporter, BugReportRequest request) {
        BugReport report = new BugReport(reporter, request.title(), request.screen(), request.description());
        return reports.save(report).getId();
    }

    @Transactional(readOnly = true)
    public Page<BugReportItem> list(int page) {
        int index = Math.max(0, Math.min(page, Integer.MAX_VALUE / PAGE_SIZE));
        return reports.newest(PageRequest.of(index, PAGE_SIZE));
    }
}

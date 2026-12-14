package spring.study.report.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import spring.study.report.dto.BugReportItem;
import spring.study.report.entity.BugReport;

public interface BugReportRepository extends JpaRepository<BugReport, Long> {
    @Query("""
            select new spring.study.report.dto.BugReportItem(
                b.id, b.title, b.screen, b.description, b.registerTime, m.id, m.name)
            from BugReport b join b.reporter m
            order by b.id desc
            """)
    Page<BugReportItem> newest(Pageable page);
}

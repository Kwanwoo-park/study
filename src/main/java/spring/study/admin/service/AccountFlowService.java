package spring.study.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.dto.AccountFlowTotals;
import spring.study.admin.repository.AccountFlowRepository;
import spring.study.common.component.PageQueries;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AccountFlowService {
    private static final int PAGE_SIZE = 30;

    private final AccountFlowRepository repository;

    @Transactional(readOnly = true)
    public Report report(int days, AccountTransactionType type, int page) {
        LocalDate today = LocalDate.now();
        LocalDate firstDay = days == 0 ? null : today.minusDays(days - 1L);
        LocalDateTime start = firstDay == null ? null : firstDay.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();
        PageRequest request = PageQueries.newestFirst(page, PAGE_SIZE, "transactionTime");
        Page<AccountFlowRow> rows = PageQueries.withLastPageFallback(request,
                pageable -> repository.findRows(start, end, type, pageable));
        return new Report(firstDay, today, rows, repository.totals(start, end, type));
    }

    public record Report(LocalDate firstDay, LocalDate lastDay, Page<AccountFlowRow> rows, AccountFlowTotals totals) {
    }
}

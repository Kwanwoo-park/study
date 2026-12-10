package spring.study.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.dto.AccountFlowTotals;
import spring.study.admin.repository.AccountFlowRepository;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class AccountFlowService {
    private static final int PAGE_SIZE = 30;

    private final AccountFlowRepository repository;

    @Transactional(readOnly = true)
    public Report report(int days, AccountTransactionType type, int page) {
        LocalDate today = LocalDate.now();
        LocalDate firstDay = days == 0 ? null : today.minusDays(days - 1L);
        var start = firstDay == null ? null : firstDay.atStartOfDay();
        var end = today.plusDays(1).atStartOfDay();
        int pageNumber = page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE ? 0 : page;
        PageRequest pageable = PageRequest.of(pageNumber, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "transactionTime", "id"));
        Page<AccountFlowRow> rows = repository.findRows(start, end, type, pageable);
        if (rows.isEmpty() && pageNumber > 0) {
            rows = repository.findRows(start, end, type, pageable.withPage(Math.max(0, rows.getTotalPages() - 1)));
        }
        return new Report(firstDay, today, rows, repository.totals(start, end, type));
    }

    public record Report(LocalDate firstDay, LocalDate lastDay, Page<AccountFlowRow> rows, AccountFlowTotals totals) {
    }
}

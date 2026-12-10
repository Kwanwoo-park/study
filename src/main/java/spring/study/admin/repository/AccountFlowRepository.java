package spring.study.admin.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionType;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.dto.AccountFlowTotals;

import java.time.LocalDateTime;

public interface AccountFlowRepository extends Repository<AccountTransaction, Long> {
    @Query("""
            select new spring.study.admin.dto.AccountFlowRow(t.id, t.transactionTime, t.transactionType,
                t.transactionStatus, debited.account, credited.account, t.amount, t.fee)
            from AccountTransaction t
            left join t.withdrawalAccount debited
            left join t.depositAccount credited
            where (:start is null or t.transactionTime >= :start) and t.transactionTime < :end
                and (:type is null or t.transactionType = :type)
            """)
    Page<AccountFlowRow> findRows(LocalDateTime start, LocalDateTime end, AccountTransactionType type, Pageable pageable);

    @Query("""
            select new spring.study.admin.dto.AccountFlowTotals(
                coalesce(sum(case when t.withdrawalAccount is not null and t.depositAccount is not null
                    then cast(t.amount as BigDecimal) else 0 end), 0),
                coalesce(sum(case when t.withdrawalAccount is null and t.depositAccount is not null
                    then cast(t.amount as BigDecimal) else 0 end), 0),
                coalesce(sum(case when t.withdrawalAccount is not null and t.depositAccount is null
                    then cast(t.amount as BigDecimal) else 0 end), 0))
            from AccountTransaction t
            where (:start is null or t.transactionTime >= :start) and t.transactionTime < :end
                and (:type is null or t.transactionType = :type)
                and t.transactionStatus in (COMPLETED, CANCELED)
            """)
    AccountFlowTotals totals(LocalDateTime start, LocalDateTime end, AccountTransactionType type);
}

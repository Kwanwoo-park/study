package spring.study.account.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountTransaction;

import jakarta.persistence.LockModeType;
import java.util.Optional;

@Repository
public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {
    Optional<AccountTransaction> findByOperationKey(String operationKey);

    @Query(value = """
            select new spring.study.account.dto.AccountTransactionResponseDto(
                t.id, t.transactionType, t.paymentPurpose, t.transactionStatus, t.amount, t.fee,
                debit.account, credit.account, t.balanceAfterTransaction, t.memo, t.counterpartyName, t.transactionTime,
                case when debit.member.id = :viewerId then true else false end,
                case when credit.member.id = :viewerId then true else false end)
            from AccountTransaction t
            left join t.withdrawalAccount debit
            left join t.depositAccount credit
            where t.withdrawalAccount.account = :number or t.depositAccount.account = :number
            """, countQuery = """
            select count(t) from AccountTransaction t
            where t.withdrawalAccount.account = :number or t.depositAccount.account = :number
            """)
    Page<AccountTransactionResponseDto> history(String number, Long viewerId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"withdrawalAccount", "depositAccount"})
    Optional<AccountTransaction> findForUpdateById(Long id);

    @EntityGraph(attributePaths = {"withdrawalAccount", "depositAccount"})
    @Transactional(readOnly = true)
    Page<AccountTransaction> findByWithdrawalAccountOrDepositAccount(Account withdrawalAccount, Account depositAccount, Pageable pageable);

    @EntityGraph(attributePaths = {"withdrawalAccount", "depositAccount"})
    @Transactional(readOnly = true)
    Page<AccountTransaction> findByWithdrawalAccount(Account withdrawalAccount, Pageable pageable);

    @EntityGraph(attributePaths = {"withdrawalAccount", "depositAccount"})
    @Transactional(readOnly = true)
    Page<AccountTransaction> findByDepositAccount(Account depositAccount, Pageable pageable);
}

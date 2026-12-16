package spring.study.account.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountTransaction;

import jakarta.persistence.LockModeType;
import java.util.Optional;

@Repository
public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {
    Optional<AccountTransaction> findByOperationKey(String operationKey);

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

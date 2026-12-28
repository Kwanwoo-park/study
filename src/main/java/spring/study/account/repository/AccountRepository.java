package spring.study.account.repository;

import jakarta.persistence.LockModeType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountType;
import spring.study.account.dto.AccountNumberProjection;
import spring.study.account.dto.AccountOption;
import spring.study.account.dto.TransferRecipient;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.Collection;

@Repository
public interface AccountRepository extends JpaRepository<Account, String> {
    @Transactional(readOnly = true)
    List<AccountNumberProjection> findByAccountTypeAndAccountStatusInAndSavingsAutoTransfer_NextPaymentDateLessThanEqual(AccountType accountType, Collection<AccountStatus> statuses, LocalDate processingDate);

    @Transactional(readOnly = true)
    boolean existsBySavingsAutoTransfer_SourceAccountAndAccountStatusIn(Account sourceAccount, Collection<AccountStatus> statuses);

    @Query("""
            select a.account from account a where a.accountStatus = :status
              and a.interestDetail.maturityAt <= :now and a.account > :after
            order by a.account
            """)
    List<String> dueForMaturity(AccountStatus status, LocalDateTime now, String after, org.springframework.data.domain.Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional(readOnly = true)
    List<Account> findByMemberOrderByAccount(Member member);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional(readOnly = true)
    Optional<Account> findByAccount(String account);

    @Query("select a.member.id from account a where a.account = :number and a.accountStatus <> :excluded")
    Optional<Long> findOwnerId(String number, AccountStatus excluded);

    @Transactional(readOnly = true)
    @EntityGraph(attributePaths = {"interestDetail", "savingsAutoTransfer"})
    List<Account> findByMemberAndAccountStatusNot(Member member, AccountStatus excluded);

    boolean existsByMemberAndAccountStatusAndAccountTypeIn(Member member, AccountStatus status, Collection<AccountType> types);

    @Query("""
            select new spring.study.account.dto.TransferRecipient(a.account, a.name, a.accountType)
            from account a
            where a.member = :member and a.accountStatus = :status and a.accountType in :types
            """)
    List<TransferRecipient> findRecipients(Member member, AccountStatus status, Collection<AccountType> types);

    @Transactional(readOnly = true)
    boolean existsByMemberAndAccountTypeAndAccountStatus(Member member, AccountType accountType, AccountStatus accountStatus);

    @Transactional(readOnly = true)
    List<AccountOption> findOptionsByMemberAndAccountTypeAndAccountStatus(Member member, AccountType type, AccountStatus status);

    List<AccountNumberProjection> findFirst2ByMemberAndAccountTypeAndAccountStatus(
            Member member, AccountType type, AccountStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Account> findByAccountAndMemberAndAccountTypeAndAccountStatus(
            String account, Member member, AccountType type, AccountStatus status);

    @Transactional
    void deleteByMember(Member member);
}

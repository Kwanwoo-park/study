package spring.study.account.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountType;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.service.AccountService;
import spring.study.admin.service.AccountFlowService;
import static org.assertj.core.api.Assertions.assertThat;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import org.springframework.context.annotation.Import;
import java.time.LocalDateTime;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.ANY,
        connection = EmbeddedDatabaseConnection.H2
)
@Import({AccountService.class, AccountFlowService.class})
class AccountNormalizationPersistenceTest {
    @Autowired private AccountService accountService;
    @Autowired private AccountTransactionRepository transactions;
    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired private AccountFlowService flow;

    @Test
    void transactionFlowCountsPostedMovementsAndTheirReversalsInEachDirection() {
        Account a = accountRepository.save(account("9191234", AccountType.DEPOSIT_WITHDRAWAL));
        Account b = accountRepository.save(account("9195678", AccountType.DEPOSIT_WITHDRAWAL));
        LocalDateTime now = LocalDateTime.now();
        movement(null, a, AccountTransactionType.DEPOSIT, AccountTransactionStatus.CANCELED, 150, now);
        movement(a, null, AccountTransactionType.CANCEL, AccountTransactionStatus.COMPLETED, 150, now);
        movement(a, b, AccountTransactionType.TRANSFER, AccountTransactionStatus.COMPLETED, 75, now);
        movement(a, b, AccountTransactionType.TRANSFER, AccountTransactionStatus.FAILED, 30, now);
        movement(null, a, AccountTransactionType.DEPOSIT, AccountTransactionStatus.COMPLETED, 25, now.minusDays(10));
        entityManager.flush();
        entityManager.clear();

        var report = flow.report(7, null, 0);
        assertThat(report.totals().inflow()).isEqualByComparingTo("150");
        assertThat(report.totals().outflow()).isEqualByComparingTo("150");
        assertThat(report.totals().betweenAccounts()).isEqualByComparingTo("75");
        assertThat(report.rows().getTotalElements()).isEqualTo(4);
        var row = report.rows().getContent().get(0);
        assertThat(row.status()).isEqualTo(AccountTransactionStatus.FAILED);
        assertThat(row.withdrawalAccount()).isEqualTo("•••• 1234");
        assertThat(row.depositAccount()).isEqualTo("•••• 5678");
        assertThat(flow.report(0, null, 0).rows().getTotalElements()).isEqualTo(5);
        assertThat(flow.report(30, AccountTransactionType.DEPOSIT, 0).totals().inflow()).isEqualByComparingTo("175");
        assertThat(flow.report(7, AccountTransactionType.FEE, 0).totals().inflow()).isEqualByComparingTo("0");
    }

    private void movement(Account from, Account to, AccountTransactionType type, AccountTransactionStatus status,
                          long amount, LocalDateTime time) {
        transactions.save(AccountTransaction.builder().withdrawalAccount(from).depositAccount(to)
                .transactionType(type).transactionStatus(status).amount(amount).transactionTime(time).build());
    }

    @Test
    void deletionAndWithdrawalKeepAccountTransactionHistory() {
        Member owner = owner();
        Account checking = account("9191000", AccountType.DEPOSIT_WITHDRAWAL);
        checking.setMember(owner);
        accountRepository.saveAndFlush(checking);
        AccountTransaction history = transactions.saveAndFlush(AccountTransaction.builder()
                .depositAccount(checking).transactionType(AccountTransactionType.DEPOSIT)
                .transactionStatus(AccountTransactionStatus.COMPLETED).amount(10000L)
                .transactionTime(LocalDateTime.now()).build());

        accountService.deleteByAccount(checking.getAccount());
        accountService.deleteByMember(owner);
        entityManager.remove(owner);
        entityManager.flush();
        entityManager.clear();

        Account saved = accountRepository.findById(checking.getAccount()).orElseThrow();
        assertEquals(AccountStatus.DELETED, saved.getAccountStatus());
        assertNull(saved.getMember());
        assertEquals(saved.getAccount(), transactions.findById(history.getId()).orElseThrow().getDepositAccount().getAccount());
    }

    @Test
    void withdrawalRequiresZeroBalancesAndTerminatedInterestAccounts() {
        Member owner = owner();
        Account checking = account("9191000", AccountType.DEPOSIT_WITHDRAWAL);
        checking.setMember(owner);
        checking.setAmount(10000L);
        Account savedChecking = accountRepository.saveAndFlush(checking);
        assertThrows(spring.study.common.exception.BusinessStateException.class, () -> accountService.deleteByMember(owner));
        savedChecking.setAmount(0L);
        Account savings = account("9192000", AccountType.INSTALLMENT_SAVINGS);
        savings.setMember(owner);
        accountRepository.saveAndFlush(savings);
        assertThrows(spring.study.common.exception.BusinessStateException.class, () -> accountService.deleteByMember(owner));
    }

    private Member owner() {
        return entityManager.persistAndFlush(Member.builder().email("owner@example.test").pwd("hash").name("owner")
                .role(Role.USER).phone("010-1111-2222").birth("2000-01-01").profile("profile.png").build());
    }

    private Account account(String number, AccountType accountType) {
        return Account.builder()
                .account(number)
                .amount(0L)
                .name(number)
                .accountType(accountType)
                .build();
    }
}

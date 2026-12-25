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
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    spring.study.payment.PaymentApproval approval;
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

    @Test
    @org.springframework.test.annotation.DirtiesContext
    void transferAndDepositRetriesReturnTheOriginalResult(
            @Autowired org.springframework.transaction.PlatformTransactionManager manager) throws Exception {
        var member = owner();
        var debit = account("100", AccountType.DEPOSIT_WITHDRAWAL);
        debit.setMember(member);
        debit.setAmount(100_000L);
        var credit = account("200", AccountType.DEPOSIT_WITHDRAWAL);
        credit.setMember(member);
        accountRepository.saveAllAndFlush(List.of(debit, credit));
        long initial = transactions.count();
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        var alerts = org.mockito.Mockito.mock(spring.study.account.component.TransactionAlerts.class);
        var facade = new spring.study.account.facade.AccountFacade(accountService,
                new spring.study.account.service.AccountTransactionService(transactions),
                alerts,
                new spring.study.common.component.TransactionRunner(manager));
        var key = java.util.UUID.randomUUID();
        var request = new spring.study.account.dto.AccountTranDto();
        request.setOperationKey(key);
        request.setAccount("100");
        request.setTranAccount("200");
        request.setAmount(10_000L);
        var gate = new java.util.concurrent.CyclicBarrier(2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> transfer = () -> {
                gate.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return facade.tranAccount(request, member).getStatusCode().value();
            };
            var firstTransfer = pool.submit(transfer);
            var retry = pool.submit(transfer);
            assertThat(firstTransfer.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(retry.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(facade.tranAccount(request, member).getStatusCode().value()).isEqualTo(200);
        assertThat(transactions.count()).isEqualTo(initial + 1L);
        assertThat(accountRepository.findById("100").orElseThrow().getAmount()).isEqualTo(90_000L);
        assertThat(accountRepository.findById("200").orElseThrow().getAmount()).isEqualTo(10_000L);
        org.mockito.Mockito.verify(alerts).send(org.mockito.ArgumentMatchers.any());
        var deposit = new spring.study.account.dto.AccountTranDto();
        deposit.setAccount("100");
        deposit.setOperationKey(key);
        deposit.setAmount(10_000L);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> facade.deposit(deposit, member))
                .isInstanceOf(spring.study.common.exception.BusinessStateException.class);
        deposit.setOperationKey(java.util.UUID.randomUUID());
        var first = facade.deposit(deposit, member);
        assertThat(facade.deposit(deposit, member)).isEqualTo(first);
        assertThat(transactions.count()).isEqualTo(initial + 2L);
        assertThat(accountRepository.findById("100").orElseThrow().getAmount()).isEqualTo(100_000L);
    }
}

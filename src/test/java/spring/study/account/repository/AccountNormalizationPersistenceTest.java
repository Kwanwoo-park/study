package spring.study.account.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import spring.study.H2JpaTest;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.dto.AccountOption;
import spring.study.account.dto.AccountResponseDto;
import spring.study.account.dto.AccountTranDto;
import spring.study.account.dto.TransferRecipient;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountType;
import spring.study.account.facade.AccountApiFacade;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.service.AccountFlowService;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static spring.study.payment.PaymentTestSupport.together;

@H2JpaTest
@Import({AccountService.class, AccountFlowService.class, AccountTransactionService.class})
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
    void recipientAndPaymentSelectorsReadOnlyTheirOwnFields() {
        Member member = owner();
        Account checking = account("101", AccountType.DEPOSIT_WITHDRAWAL);
        checking.setMember(member);
        checking.setAmount(200_000L);
        Account saved = accountRepository.saveAndFlush(checking);
        Account savings = account("102", AccountType.INSTALLMENT_SAVINGS);
        savings.setMember(member);
        savings.configureAutoSavings(saved, 10_000L, 10, LocalDate.now());
        Account deposit = account("103", AccountType.TIME_DEPOSIT);
        deposit.setMember(member);
        Account deleted = account("104", AccountType.DEPOSIT_WITHDRAWAL);
        deleted.setMember(member);
        deleted.setAccountStatus(AccountStatus.DELETED);
        accountRepository.saveAllAndFlush(List.of(savings, deposit, deleted));
        entityManager.clear();

        Statistics stats = entityManager.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long statements = stats.getPrepareStatementCount();
            long loaded = stats.getEntityLoadCount();
            assertThat(accountService.hasTransferRecipient(member)).isTrue();
            List<TransferRecipient> recipients = accountService.transferRecipients(member);
            assertThat(recipients).containsExactlyInAnyOrder(new TransferRecipient("101", "101", "입출금"),
                    new TransferRecipient("102", "102", "적금"));
            JsonNode result = new ObjectMapper().valueToTree(recipients.get(0));
            assertThat(result.size()).isEqualTo(3);
            assertThat(result.has("amount")).isFalse();
            assertThat(accountService.paymentOptions(member)).containsExactly(new AccountOption("101", "101", 200_000L));
            assertThat(stats.getEntityLoadCount() - loaded).isZero();
            assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(3);

            statements = stats.getPrepareStatementCount();
            List<AccountResponseDto> accounts = accountService.findByMember(member);
            assertThat(accounts).extracting(AccountResponseDto::getAccount).containsExactlyInAnyOrder("101", "102", "103");
            assertThat(accounts).filteredOn(row -> row.getAccount().equals("102")).singleElement()
                    .satisfies(row -> assertThat(row.getSavingsSourceAccount()).isEqualTo("101"));
            assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(1);
        } finally {
            stats.setStatisticsEnabled(enabled);
        }

        AccountCreateRequestDto request = new AccountCreateRequestDto();
        request.setAccountType(AccountType.INSTALLMENT_SAVINGS);
        request.setMonthlySavingsAmount(10_000L);
        request.setMonthlySavingsDay(10);
        request.setAutoTerminationAcknowledged(true);
        AccountService.OpenedAccount opened = accountService.createAccount(member, request);
        assertThat(opened.source().getAccount()).isEqualTo("101");
        assertThat(opened.source().getAmount()).isEqualTo(190_000L);
        assertThat(opened.account().getAmount()).isEqualTo(10_000L);
        request.setSavingsSourceAccount("102");
        assertThrows(IllegalArgumentException.class, () -> accountService.createAccount(member, request));
    }

    @Test
    void timeDepositRecordsTheActualOpeningBalance(
            @Autowired AccountTransactionService ledger, @Autowired PlatformTransactionManager manager) {
        Member member = owner();
        Account checking = account("110", AccountType.DEPOSIT_WITHDRAWAL);
        checking.setMember(member);
        checking.setAmount(90_000L);
        accountRepository.saveAndFlush(checking);
        AccountCreateRequestDto request = new AccountCreateRequestDto();
        request.setAccountType(AccountType.TIME_DEPOSIT);
        request.setTimeDepositSourceAccount("110");
        request.setTimeDepositAmount(40_000L);
        request.setMaturityMonths(6);

        AccountApiFacade facade = new AccountApiFacade(accountService, ledger, mock(TransactionAlerts.class),
                new TransactionRunner(manager));
        ResponseEntity<?> response = facade.create(member, request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String number = new ObjectMapper().valueToTree(response.getBody()).path("accountNum").asText();
        entityManager.flush();
        entityManager.clear();
        Account deposit = accountRepository.findById(number).orElseThrow();
        assertThat(deposit.getMaturityMonths()).isEqualTo(6);
        assertThat(deposit.getAmount()).isEqualTo(40_000L);
        assertThat(accountRepository.findById("110").orElseThrow().getAmount()).isEqualTo(50_000L);
        assertThat(ledger.findByDepositAccount(deposit, 0).getContent()).singleElement().satisfies(entry -> {
            assertThat(entry.getTransactionType()).isEqualTo(AccountTransactionType.TIME_DEPOSIT_OPENING);
            assertThat(entry.getAmount()).isEqualTo(deposit.getAmount());
            assertThat(entry.getBalanceAfterTransaction()).isEqualTo(50_000L);
        });
    }

    @Test
    void historyProjectsOnlyOwnedBalancesAndKeepsOneSidedTransactions(
            @Autowired AccountTransactionService ledger, @Autowired PlatformTransactionManager manager) {
        Member sender = owner();
        Member recipient = entityManager.persistAndFlush(Member.builder().email("recipient@example.test").pwd("hash")
                .name("recipient").role(Role.USER).phone("000-0000-0002").birth("2000-01-01").profile("p.png").build());
        Account debit = account("201", AccountType.DEPOSIT_WITHDRAWAL);
        debit.setMember(sender);
        debit.setAmount(123_456L);
        Account credit = account("202", AccountType.DEPOSIT_WITHDRAWAL);
        credit.setMember(recipient);
        credit.setAmount(30_000L);
        debit = accountRepository.save(debit);
        credit = accountRepository.save(credit);
        LocalDateTime now = LocalDateTime.now();
        ledger.recordDeposit(credit, 10_000L, now.minusMinutes(2));
        ledger.recordTransfer(debit, credit, 10_000L, now.minusMinutes(1));
        ledger.recordPayment(debit, credit, 10_000L, "유료 게시글");
        entityManager.flush();
        entityManager.clear();

        AccountApiFacade facade = new AccountApiFacade(accountService, ledger, mock(TransactionAlerts.class),
                new TransactionRunner(manager));
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Statistics stats = entityManager.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long statements = stats.getPrepareStatementCount();
            long loaded = stats.getEntityLoadCount();
            JsonNode page = mapper.valueToTree(facade.getListByAccount("202", 0, recipient).getBody());
            JsonNode entries = page.get("list");
            assertThat(entries.size()).isEqualTo(3);
            assertThat(entries.get(0).has("withdrawalAccount")).isFalse();
            assertThat(entries.get(0).has("balanceAfterTransaction")).isFalse();
            assertThat(entries.get(1).has("balanceAfterTransaction")).isFalse();
            assertThat(entries.get(1).get("cancelable").asBoolean()).isFalse();
            assertThat(entries.get(2).get("balanceAfterTransaction").asLong()).isEqualTo(30_000L);
            assertThat(entries.get(2).get("cancelable").asBoolean()).isTrue();
            assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(2);
            assertThat(stats.getEntityLoadCount() - loaded).isZero();
        } finally {
            stats.setStatisticsEnabled(enabled);
        }

        JsonNode own = mapper.valueToTree(facade.getListByAccount("201", 0, sender).getBody());
        assertThat(own.at("/list/1/cancelable").asBoolean()).isTrue();
        assertThat(own.at("/list/1/balanceAfterTransaction").asLong()).isEqualTo(123_456L);
        assertThat(facade.getListByAccount("202", 0, sender).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(facade.getListByAccount("404", 0, sender).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        for (int i = 0; i < 18; i++) ledger.recordDeposit(credit, 10_000L, now.minusDays(i + 2L));
        entityManager.flush();
        entityManager.clear();
        JsonNode full = mapper.valueToTree(facade.getListByAccount("202", 0, recipient).getBody());
        assertThat(full.get("totalElements").asLong()).isEqualTo(21L);
        assertThat(full.get("totalPages").asInt()).isEqualTo(2);
        assertThat(full.get("hasNext").asBoolean()).isTrue();
    }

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

        AccountFlowService.Report report = flow.report(7, null, 0);
        assertThat(report.totals().inflow()).isEqualByComparingTo("150");
        assertThat(report.totals().outflow()).isEqualByComparingTo("150");
        assertThat(report.totals().betweenAccounts()).isEqualByComparingTo("75");
        assertThat(report.rows().getTotalElements()).isEqualTo(4);
        AccountFlowRow row = report.rows().getContent().get(0);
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
    void depositReversalDebitsOnlyTheOriginalAccountAndKeepsBothEntries(
            @Autowired AccountTransactionService ledger, @Autowired PlatformTransactionManager manager) {
        Member member = owner();
        Account checking = account("9193000", AccountType.DEPOSIT_WITHDRAWAL);
        checking.setMember(member);
        checking.setAmount(10_000L);
        Account saved = accountRepository.saveAndFlush(checking);
        Long depositId = ledger.recordDeposit(saved, 10_000L, LocalDateTime.now()).getId();
        entityManager.flush();
        entityManager.clear();

        AccountApiFacade facade = new AccountApiFacade(accountService, ledger,
                mock(TransactionAlerts.class), new TransactionRunner(manager));
        assertThat(facade.cancel(depositId, member).getStatusCode()).isEqualTo(HttpStatus.OK);
        entityManager.flush();
        entityManager.clear();

        Account current = accountRepository.findById("9193000").orElseThrow();
        assertThat(current.getAmount()).isZero();
        assertThat(transactions.findById(depositId).orElseThrow().getTransactionStatus())
                .isEqualTo(AccountTransactionStatus.CANCELED);
        assertThat(ledger.findByAccount(current, 0)).hasSize(2)
                .filteredOn(entry -> entry.getTransactionType() == AccountTransactionType.CANCEL)
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getWithdrawalAccount().getAccount()).isEqualTo(current.getAccount());
                    assertThat(entry.getDepositAccount()).isNull();
                    assertThat(entry.getBalanceAfterTransaction()).isZero();
                });
    }

    @Test
    @org.springframework.test.annotation.DirtiesContext
    void transferAndDepositRetriesReturnTheOriginalResult(
            @Autowired AccountTransactionService transactionService,
            @Autowired PlatformTransactionManager manager) throws Exception {
        Member member = owner();
        Account debit = account("100", AccountType.DEPOSIT_WITHDRAWAL);
        debit.setMember(member);
        debit.setAmount(100_000L);
        Account credit = account("200", AccountType.DEPOSIT_WITHDRAWAL);
        credit.setMember(member);
        accountRepository.saveAllAndFlush(List.of(debit, credit));
        long initial = transactions.count();
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        TransactionAlerts alerts = mock(TransactionAlerts.class);
        AccountApiFacade facade = new AccountApiFacade(accountService,
                transactionService, alerts,
                new TransactionRunner(manager));
        UUID key = UUID.randomUUID();
        AccountTranDto request = new AccountTranDto();
        request.setOperationKey(key);
        request.setAccount("100");
        request.setTranAccount("200");
        request.setAmount(10_000L);
        Callable<Integer> transfer = () -> facade.tranAccount(request, member).getStatusCode().value();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> facade.transferReceipt(request, member))
                .isInstanceOf(spring.study.common.exception.BusinessStateException.class);
        request.setReceiptOnly(true);
        org.assertj.core.api.Assertions.assertThatThrownBy(transfer::call)
                .isInstanceOf(spring.study.common.exception.BusinessStateException.class);
        assertThat(transactions.count()).isEqualTo(initial);
        request.setReceiptOnly(false);
        assertThat(together(transfer, transfer)).containsExactly(200, 200);
        assertThat(facade.transferReceipt(request, member).getStatusCode().value()).isEqualTo(200);
        request.setReceiptOnly(true);
        assertThat(facade.tranAccount(request, member).getStatusCode().value()).isEqualTo(200);
        assertThat(transactions.count()).isEqualTo(initial + 1L);
        assertThat(accountRepository.findById("100").orElseThrow().getAmount()).isEqualTo(90_000L);
        assertThat(accountRepository.findById("200").orElseThrow().getAmount()).isEqualTo(10_000L);
        org.mockito.Mockito.verify(alerts).send(org.mockito.ArgumentMatchers.any());
        AccountTranDto deposit = new AccountTranDto();
        deposit.setAccount("100");
        deposit.setOperationKey(key);
        deposit.setAmount(10_000L);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> facade.deposit(deposit, member))
                .isInstanceOf(spring.study.common.exception.BusinessStateException.class);
        deposit.setOperationKey(java.util.UUID.randomUUID());
        ResponseEntity<?> first = facade.deposit(deposit, member);
        assertThat(facade.deposit(deposit, member)).isEqualTo(first);
        assertThat(transactions.count()).isEqualTo(initial + 2L);
        assertThat(accountRepository.findById("100").orElseThrow().getAmount()).isEqualTo(100_000L);
    }
}

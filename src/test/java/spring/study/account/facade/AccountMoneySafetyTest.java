package spring.study.account.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountSettlementResult;
import spring.study.account.dto.AccountTranDto;
import spring.study.account.dto.AccountTransactionCancellation;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountType;
import spring.study.account.entity.CancellationEligibility;
import spring.study.account.repository.AccountRepository;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountMoneySafetyTest {
    private final AccountRepository repository = mock(AccountRepository.class);
    private final AccountTransactionService transactionService = mock(AccountTransactionService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final TransactionRunner transactions = mock(TransactionRunner.class);
    private final spring.study.payment.PaymentApproval approval = mock(spring.study.payment.PaymentApproval.class);
    private final AccountApiFacade facade = new AccountApiFacade(new AccountService(repository, approval), transactionService,
            new TransactionAlerts(notifications), transactions);

    @BeforeEach
    void setUp() {
        when(transactions.write(any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
    }

    @ParameterizedTest
    @EnumSource(value = AccountType.class, names = {"INSTALLMENT_SAVINGS", "TIME_DEPOSIT"})
    void interestAccountsCannotFundTransfers(AccountType type) {
        Member owner = Member.builder().id(1L).build();
        Account source = account("100", owner, type, 200_000L);
        Account target = account("200", owner, AccountType.DEPOSIT_WITHDRAWAL, 0L);
        when(repository.findByAccount("100")).thenReturn(Optional.of(source));
        when(repository.findByAccount("200")).thenReturn(Optional.of(target));
        AccountTranDto request = new AccountTranDto();
        request.setAccount("100");
        request.setTranAccount("200");
        request.setAmount(10_000L);

        ResponseEntity<?> response = facade.tranAccount(request, owner);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(source.getAmount()).isEqualTo(200_000L);
        assertThat(target.getAmount()).isZero();
        verifyNoInteractions(transactionService, notifications);
    }

    @Test
    void recipientCannotCancelSendersTransfer() {
        Member sender = Member.builder().id(1L).build();
        Member receiver = Member.builder().id(2L).build();
        Account source = account("100", sender, AccountType.DEPOSIT_WITHDRAWAL, 90_000L);
        Account target = account("200", receiver, AccountType.DEPOSIT_WITHDRAWAL, 10_000L);
        AccountTransaction transfer = AccountTransaction.builder().id(1L).withdrawalAccount(source).depositAccount(target)
                .transactionType(AccountTransactionType.TRANSFER).transactionStatus(AccountTransactionStatus.COMPLETED)
                .transactionTime(LocalDateTime.now()).amount(10_000L).build();
        when(transactionService.findUpdate(1L)).thenReturn(transfer);

        assertThat(new AccountTransactionResponseDto(transfer, sender).isCancelable()).isTrue();
        assertThat(new AccountTransactionResponseDto(transfer, receiver).isCancelable()).isFalse();
        assertThat(facade.cancel(1L, receiver).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(transfer.getTransactionStatus()).isEqualTo(AccountTransactionStatus.COMPLETED);
        assertThat(source.getAmount()).isEqualTo(90_000L);
        assertThat(target.getAmount()).isEqualTo(10_000L);
        verifyNoInteractions(repository, notifications);
        verify(transactionService, never()).cancelTransaction(any(), any(), any(), any());
    }

    @Test
    void cancellationIncludesTheExactOneDayDeadline() {
        Member owner = Member.builder().id(1L).build();
        LocalDateTime opened = LocalDateTime.of(2026, 1, 1, 12, 0);
        AccountTransaction deposit = AccountTransaction.builder()
                .depositAccount(account("100", owner, AccountType.DEPOSIT_WITHDRAWAL, 10_000L))
                .transactionType(AccountTransactionType.DEPOSIT).transactionStatus(AccountTransactionStatus.COMPLETED)
                .transactionTime(opened).amount(10_000L).build();

        LocalDateTime deadline = opened.plusDays(1);
        assertThat(CancellationEligibility.evaluate(deposit, owner, deadline)).isEqualTo(CancellationEligibility.ALLOWED);
        assertThat(CancellationEligibility.evaluate(deposit, owner, deadline.plusNanos(1))).isEqualTo(CancellationEligibility.EXPIRED);
    }

    @Test
    void reversalLocksInNumberOrderButReturnsMoneyToSender() {
        Member sender = Member.builder().id(1L).build();
        Account source = account("100", sender, AccountType.DEPOSIT_WITHDRAWAL, 90_000L);
        Account target = account("200", Member.builder().id(2L).build(), AccountType.DEPOSIT_WITHDRAWAL, 10_000L);
        AccountTransaction transfer = AccountTransaction.builder().id(1L).withdrawalAccount(source).depositAccount(target)
                .transactionType(AccountTransactionType.TRANSFER).transactionStatus(AccountTransactionStatus.COMPLETED)
                .transactionTime(LocalDateTime.now()).amount(10_000L).build();
        AccountTransaction reversal = AccountTransaction.builder().withdrawalAccount(target).depositAccount(source)
                .transactionType(AccountTransactionType.CANCEL).transactionStatus(AccountTransactionStatus.COMPLETED)
                .transactionTime(LocalDateTime.now()).amount(10_000L).build();
        when(transactionService.findUpdate(1L)).thenReturn(transfer);
        when(repository.findByAccount("100")).thenReturn(Optional.of(source));
        when(repository.findByAccount("200")).thenReturn(Optional.of(target));
        when(transactionService.cancelTransaction(eq(transfer), eq(target), eq(source), any()))
                .thenReturn(new AccountTransactionCancellation(transfer, reversal));

        assertThat(facade.cancel(1L, sender).getStatusCode()).isEqualTo(HttpStatus.OK);

        InOrder locks = inOrder(repository);
        locks.verify(repository).findByAccount("100");
        locks.verify(repository).findByAccount("200");
        assertThat(source.getAmount()).isEqualTo(100_000L);
        assertThat(target.getAmount()).isZero();
        assertThat(transfer.getTransactionStatus()).isEqualTo(AccountTransactionStatus.CANCELED);
        assertThat(new AccountTransactionResponseDto(transfer, sender).isCancelable()).isFalse();
    }

    @Test
    void readOnlyPreviewMatchesSameTimeSettlement() {
        Member owner = Member.builder().id(1L).build();
        Member other = Member.builder().id(2L).build();
        Account source = account("100", owner, AccountType.TIME_DEPOSIT, 1_000_000L);
        Account target = account("200", owner, AccountType.DEPOSIT_WITHDRAWAL, 20_000L);
        LocalDateTime opened = LocalDateTime.of(2026, 1, 1, 0, 0);
        LocalDateTime at = opened.plusMonths(6);
        source.setOpenedAt(opened);
        source.setMaturityAt(opened.plusYears(1));
        source.setLastInterestCalculatedAt(opened);
        when(repository.findById("100")).thenReturn(Optional.of(source));
        when(repository.findById("200")).thenReturn(Optional.of(target));
        AccountService service = new AccountService(repository, approval);

        AccountSettlementResult preview = service.previewTermination("100", "200", owner, at);
        assertThat(source.getAmount()).isEqualTo(1_000_000L);
        assertThat(source.getLastInterestCalculatedAt()).isEqualTo(opened);
        assertThat(target.getAmount()).isEqualTo(20_000L);
        assertThat(facade.previewTermination("100", "200", other).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(transactionService, notifications);
        assertThat(service.closeInterestAccount(source, target, owner, at)).isEqualTo(preview);
    }

    private Account account(String number, Member owner, AccountType type, long amount) {
        return Account.builder().account(number).member(owner).accountType(type).amount(amount).name(number).build();
    }
}

package spring.study.account.service;

import org.junit.jupiter.api.Test;
import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountType;
import spring.study.account.entity.AccountStatus;
import spring.study.account.repository.AccountRepository;
import spring.study.member.entity.Member;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AccountServiceTest {
    private final AccountRepository accountRepository = mock(AccountRepository.class);
    private final AccountService accountService = new AccountService(accountRepository, mock(spring.study.payment.PaymentApproval.class));

    @Test
    void maturitySkipsAnAccountTerminatedAfterTheBatchWasRead() {
        Account account = mock(Account.class);
        when(accountRepository.findByAccount("already-closed")).thenReturn(Optional.of(account));
        when(account.getAccountStatus()).thenReturn(AccountStatus.TERMINATED);
        accountService.markMatured("already-closed", java.time.LocalDateTime.now());
        verify(accountRepository).findByAccount("already-closed");
        verify(account, never()).accrueInterestUntil(any());
    }

    @Test
    void lowSourceBalancePreventsOpeningSavings() {
        Member member = Member.builder().id(1L).email("member@test.com").build();
        Account checking = Account.builder()
                .account("9191000")
                .amount(50_000L)
                .name("checking")
                .accountType(AccountType.DEPOSIT_WITHDRAWAL)
                .member(member)
                .build();
        when(accountRepository.findByAccountAndMemberAndAccountTypeAndAccountStatus(
                checking.getAccount(), member, AccountType.DEPOSIT_WITHDRAWAL, AccountStatus.ACTIVE
        )).thenReturn(Optional.of(checking));
        AccountCreateRequestDto request = new AccountCreateRequestDto();
        request.setAccountType(AccountType.INSTALLMENT_SAVINGS);
        request.setSavingsSourceAccount(checking.getAccount());
        request.setMonthlySavingsAmount(100_000L);
        request.setMonthlySavingsDay(15);
        request.setAutoTerminationAcknowledged(true);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> accountService.createAccount(member, request)
        );

        assertEquals("선택한 입출금 계좌의 잔액이 적금 납입 금액보다 부족합니다", exception.getMessage());
        assertEquals(50_000L, checking.getAmount());
        verify(accountRepository, never()).save(any(Account.class));
    }

}

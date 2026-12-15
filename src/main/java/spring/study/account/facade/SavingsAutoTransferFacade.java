package spring.study.account.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountSettlementResult;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountType;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.account.service.SavingAutoTransferService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SavingsAutoTransferFacade {
    private static final int PAYMENT_GRACE_DAYS = 3;

    private final SavingAutoTransferService transferService;
    private final AccountService accountService;
    private final TransactionAlerts alerts;
    private final AccountTransactionService accountTransactions;

    @Transactional(readOnly = true)
    public List<String> findDueSavingsNumbers(LocalDate processingDate) {
        return accountService.findDueSavingsNumbers(processingDate);
    }

    @Transactional
    public void processDuePayment(String savingsAccountNumber, LocalDate processingDate, LocalDateTime processingTime) {
        String sourceNumber = transferService.findSavingsSourceNumber(savingsAccountNumber);
        if (sourceNumber == null) return;
        Account savings;
        Account source;
        if (savingsAccountNumber.compareTo(sourceNumber) < 0) {
            savings = accountService.findByAccountForUpdate(savingsAccountNumber);
            source = accountService.findByAccountForUpdate(sourceNumber);
        } else {
            source = accountService.findByAccountForUpdate(sourceNumber);
            savings = accountService.findByAccountForUpdate(savingsAccountNumber);
        }
        if (!isDue(savings, processingDate) || !isValidSource(savings, source)) {
            return;
        }

        LocalDate dueDate = savings.getNextSavingsPaymentDate();
        LocalDate terminationDate = dueDate.plusDays(PAYMENT_GRACE_DAYS);

        if (!processingDate.isBefore(terminationDate)) {
            AccountSettlementResult settlement = accountService.closeInterestAccount(savings, source, savings.getMember(), processingTime);
            accountTransactions.recordSettlement(savings, source, settlement, processingTime)
                    .forEach(alerts::send);
            alerts.savingsClosed(savings, PAYMENT_GRACE_DAYS);
            return;
        }

        // Never debit another instalment after maturity.
        if (!processingTime.isBefore(savings.getMaturityAt())) return;
        long paymentAmount = savings.getMonthlySavingsAmount();
        if (source.getAmount() >= paymentAmount) {
            transferPayment(savings, source, paymentAmount, processingTime);
            return;
        }

        if (!processingDate.equals(savings.getLastSavingsFailureNotificationDate())) {
            savings.markFailureNotified(processingDate);
            alerts.paymentMissed(savings, paymentAmount, terminationDate);
        }
    }

    private boolean isDue(Account savings, LocalDate processingDate) {
        return savings != null && savings.isSavingsAutoTransferConfigured()
                && (savings.getAccountStatus() == AccountStatus.ACTIVE || savings.getAccountStatus() == AccountStatus.MATURED)
                && !savings.getNextSavingsPaymentDate().isAfter(processingDate);
    }

    private boolean isValidSource(Account savings, Account source) {
        return source != null && source.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL
                && source.getAccountStatus() == AccountStatus.ACTIVE
                && source.getMember() != null && savings.getMember() != null
                && source.getMember().getId().equals(savings.getMember().getId());
    }

    private void transferPayment(Account savings, Account source, long paymentAmount, LocalDateTime processingTime) {
        savings.accrueInterestUntil(processingTime);
        source.subAmount(paymentAmount);
        savings.addAmount(paymentAmount);

        AccountTransaction transaction = accountTransactions.recordAutoSaving(AccountTransactionType.SAVINGS_PAYMENT, savings, source, paymentAmount, processingTime);

        savings.completeSavingsPayment();
        alerts.send(transaction);
    }

}

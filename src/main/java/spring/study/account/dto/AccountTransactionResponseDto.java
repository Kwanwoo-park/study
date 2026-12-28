package spring.study.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.NoArgsConstructor;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.CancellationEligibility;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.Objects;

@Getter
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AccountTransactionResponseDto {
    private Long id;
    private AccountTransactionType transactionType;
    private AccountTransaction.PaymentPurpose paymentPurpose;
    private AccountTransactionStatus transactionStatus;
    private long amount;
    private long fee;
    private String withdrawalAccount;
    private String depositAccount;
    private Long balanceAfterTransaction;
    private String memo;
    private String counterpartyName;
    private LocalDateTime transactionTime;
    private boolean cancelable;

    public AccountTransactionResponseDto(AccountTransaction entity, Member viewer) {
        this(entity.getId(), entity.getTransactionType(), entity.getPaymentPurpose(), entity.getTransactionStatus(),
                entity.getAmount(), entity.getFee(), number(entity.getWithdrawalAccount()), number(entity.getDepositAccount()),
                entity.getBalanceAfterTransaction(), entity.getMemo(), entity.getCounterpartyName(), entity.getTransactionTime(),
                owns(entity.getWithdrawalAccount(), viewer), owns(entity.getDepositAccount(), viewer));
    }

    public AccountTransactionResponseDto(Long id, AccountTransactionType type, AccountTransaction.PaymentPurpose purpose,
                                         AccountTransactionStatus status, long amount, long fee, String debit, String credit,
                                         long balance, String memo, String counterparty, LocalDateTime time,
                                         boolean ownsDebit, boolean ownsCredit) {
        this.id = id;
        this.transactionType = type;
        this.transactionStatus = status;
        this.amount = amount;
        this.fee = fee;
        this.memo = memo;
        this.transactionTime = time;
        boolean payment = type == AccountTransactionType.PAYMENT;
        if (payment) this.paymentPurpose = Objects.requireNonNullElse(purpose, AccountTransaction.PaymentPurpose.BOARD);
        this.counterpartyName = payment ? null : counterparty;
        this.withdrawalAccount = payment && !ownsDebit ? null : debit;
        this.depositAccount = payment && !ownsCredit ? null : credit;
        // Transfers and reversals record the debited account's balance, including when viewed by the recipient.
        boolean creditBalance = debit == null || type == AccountTransactionType.TERMINATION;
        this.balanceAfterTransaction = (creditBalance ? ownsCredit : ownsDebit) ? balance : null;
        this.cancelable = CancellationEligibility.evaluate(type, status, time, ownsDebit, ownsCredit, LocalDateTime.now())
                == CancellationEligibility.ALLOWED;
    }

    private static String number(Account account) {
        return account == null ? null : account.getAccount();
    }

    private static boolean owns(Account account, Member viewer) {
        return account != null && account.isOwnedBy(viewer);
    }
}

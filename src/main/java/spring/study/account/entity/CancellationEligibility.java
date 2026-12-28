package spring.study.account.entity;

import spring.study.member.entity.Member;

import java.time.LocalDateTime;

/** Shared by the history response and the cancellation command after the ledger row is locked. */
public enum CancellationEligibility {
    ALLOWED(null),
    NOT_SENDER("계좌이체는 보낸 사람만 취소할 수 있습니다"),
    NOT_OWNER("본인 거래만 취소할 수 있습니다"),
    REVERSAL("취소 거래는 다시 취소할 수 없습니다"),
    PAYMENT("결제는 거래 내역에서 취소할 수 없습니다"),
    SAVINGS("이자, 해지 정산 및 예적금 개설 거래는 취소할 수 없습니다"),
    NOT_COMPLETED("완료된 거래만 취소할 수 있습니다"),
    EXPIRED("거래 후 하루가 지난 거래는 취소할 수 없습니다");

    private final String reason;

    CancellationEligibility(String reason) {
        this.reason = reason;
    }

    public static CancellationEligibility evaluate(AccountTransaction transaction, Member member, LocalDateTime now) {
        if (member == null || member.getId() == null) return NOT_OWNER;
        Account debit = transaction.getWithdrawalAccount();
        Account credit = transaction.getDepositAccount();
        return evaluate(transaction.getTransactionType(), transaction.getTransactionStatus(),
                transaction.getTransactionTime(), debit != null && debit.isOwnedBy(member),
                credit != null && credit.isOwnedBy(member), now);
    }

    public static CancellationEligibility evaluate(AccountTransactionType type, AccountTransactionStatus status,
                                                    LocalDateTime time, boolean ownsDebit, boolean ownsCredit,
                                                    LocalDateTime now) {
        boolean owner = switch (type) {
            case DEPOSIT, REFUND -> ownsCredit;
            default -> ownsDebit;
        };
        if (!owner) {
            return type == AccountTransactionType.TRANSFER ? NOT_SENDER : NOT_OWNER;
        }

        return switch (type) {
            case CANCEL -> REVERSAL;
            case PAYMENT -> PAYMENT;
            case INTEREST, TERMINATION, SAVINGS_PAYMENT, TIME_DEPOSIT_OPENING -> SAVINGS;
            case DEPOSIT, REFUND, TRANSFER, WITHDRAWAL, FEE -> {
                if (status != AccountTransactionStatus.COMPLETED) yield NOT_COMPLETED;
                yield now.isAfter(time.plusDays(1)) ? EXPIRED : ALLOWED;
            }
        };
    }

    public void requireAllowed() {
        if (this == NOT_OWNER || this == NOT_SENDER) throw new SecurityException(reason);
        if (this != ALLOWED) throw new IllegalArgumentException(reason);
    }
}

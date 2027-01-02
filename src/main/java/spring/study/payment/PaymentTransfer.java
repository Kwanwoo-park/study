package spring.study.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransaction.PaymentPurpose;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountService.LockedAccounts;
import spring.study.account.service.AccountTransactionService;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.math.BigDecimal;
import java.util.Locale;

import static spring.study.common.web.RequestChecks.require;

@Component
@RequiredArgsConstructor
public class PaymentTransfer {
    static final long MAX_AMOUNT = 1_000_000;
    private final AccountService accounts;
    private final AccountTransactionService ledger;
    private final NotificationService notifications;

    static void checkKey(String key) {
        require(key != null && key.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "요청 번호를 확인해 주세요.");
    }

    public static void checkAmount(long amount) {
        require(amount >= 1 && amount <= MAX_AMOUNT, "결제 금액은 1원부터 100만 원까지 가능합니다.");
    }

    // Binding JSON directly to a long can silently truncate a fractional amount.
    public static long wholeWon(BigDecimal amount) {
        require(amount != null, "금액을 입력해 주세요.");
        try {
            return amount.longValueExact();
        } catch (ArithmeticException invalid) {
            throw new IllegalArgumentException("금액은 원 단위 정수로 입력해 주세요.");
        }
    }

    static String won(long amount) {
        return String.format(Locale.KOREA, "%,d원", amount);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AccountTransaction send(Member sender, String debit, Member recipient, String payout,
                                   long amount, PaymentPurpose purpose, String memo, String reference) {
        checkAmount(amount);
        require(debit != null && debit.matches("[0-9]{1,32}"), "결제 계좌를 선택해 주세요.");
        require(!recipient.isAccessBlocked(), "상대방이 지금 결제를 받을 수 없습니다.");
        LockedAccounts pair = accounts.lockPair(debit, payout);
        accounts.pay(pair.source(), sender, pair.target(), recipient, amount, memo, purpose + ":" + reference);
        return ledger.recordPayment(pair.source(), pair.target(), amount, memo, purpose);
    }

    public void alert(Member member, String message, String link) {
        notifications.createUngrouped(member, message, Group.TRAN, link);
    }
}

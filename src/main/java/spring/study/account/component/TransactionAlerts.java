package spring.study.account.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class TransactionAlerts {
    private final NotificationService notifications;

    public void send(AccountTransaction transaction) {
        String amount = won(transaction.getAmount());
        String status = transaction.getTransactionStatus() == AccountTransactionStatus.CANCELED ? "취소" : "완료";
        deliver(transaction.getWithdrawalAccount(), " 계좌에서 " + amount + " 출금 거래가 " + status + "되었습니다.");
        deliver(transaction.getDepositAccount(), " 계좌에서 " + amount + " 입금 거래가 " + status + "되었습니다.");
    }

    public void paymentMissed(Account savings, long amount, LocalDate deadline) {
        deliver(savings, " 계좌의 " + won(amount) + " 자동이체가 잔액 부족으로 실패했습니다. "
                + deadline + "까지 납입되지 않으면 자동 해지됩니다.");
    }

    public void savingsClosed(Account savings, int graceDays) {
        deliver(savings, " 계좌가 자동이체일로부터 " + graceDays + "일 동안 미납되어 자동 해지되었습니다.");
    }

    private void deliver(Account account, String message) {
        if (account == null || account.getMember() == null) return;
        notifications.createNotification(account.getMember(), account.getName() + message, Group.TRAN, account.getAccount());
    }

    private String won(long amount) {
        return NumberFormat.getNumberInstance(Locale.KOREA).format(amount) + "원";
    }
}

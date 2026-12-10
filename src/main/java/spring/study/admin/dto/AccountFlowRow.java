package spring.study.admin.dto;

import spring.study.account.entity.AccountTransactionStatus;
import spring.study.account.entity.AccountTransactionType;

import java.time.LocalDateTime;

public record AccountFlowRow(Long id, LocalDateTime time, AccountTransactionType type, AccountTransactionStatus status,
                             String withdrawalAccount, String depositAccount, long amount, long fee) {
    public AccountFlowRow {
        withdrawalAccount = mask(withdrawalAccount);
        depositAccount = mask(depositAccount);
    }

    private static String mask(String account) {
        if (account == null) return "—";
        if (account.length() <= 4) return "••••";
        return "•••• " + account.substring(account.length() - 4);
    }
}

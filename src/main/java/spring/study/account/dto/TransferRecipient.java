package spring.study.account.dto;

import spring.study.account.entity.AccountType;

/** Only the fields a sender needs to identify a destination account. */
public record TransferRecipient(String account, String name, String type) {
    public TransferRecipient(String account, String name, AccountType accountType) {
        this(account, name, accountType.getDisplayName());
    }
}

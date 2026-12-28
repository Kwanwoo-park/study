package spring.study.account.dto;

/** The only account fields exposed by the payment selectors. */
public record AccountOption(String account, String name, long amount) {}

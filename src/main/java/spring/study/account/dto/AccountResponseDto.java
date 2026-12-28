package spring.study.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.NoArgsConstructor;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountType;
import spring.study.account.entity.AccountStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalDate;

@Getter
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AccountResponseDto {
    private String account;
    private long amount;
    private String name;
    private AccountType accountType;
    private AccountStatus accountStatus;
    private BigDecimal annualInterestRatePercent;
    private LocalDateTime maturityAt;
    private long estimatedInterest;
    private String savingsSourceAccount;
    private Long monthlySavingsAmount;
    private Integer monthlySavingsDay;
    private LocalDate nextSavingsPaymentDate;
    private Integer maturityMonths;
    private boolean outgoingTransferAllowed;
    private boolean depositAllowed;

    public AccountResponseDto(Account entity) {
        this.account = entity.getAccount();
        this.amount = entity.getAmount();
        this.name = entity.getName();
        this.accountType = entity.getAccountType();
        this.accountStatus = entity.getAccountStatus();
        this.annualInterestRatePercent = entity.getAnnualInterestRate().multiply(BigDecimal.valueOf(100L));
        this.maturityAt = entity.getMaturityAt();
        this.estimatedInterest = entity.getAccountStatus() == AccountStatus.TERMINATED
                ? entity.getInterestPaidAmount()
                : entity.interestAt(LocalDateTime.now()).setScale(0, RoundingMode.DOWN).longValue();
        this.savingsSourceAccount = entity.getSavingsSourceAccount() == null
                ? null
                : entity.getSavingsSourceAccount().getAccount();
        this.monthlySavingsAmount = entity.getMonthlySavingsAmount();
        this.monthlySavingsDay = entity.getMonthlySavingsDay();
        this.nextSavingsPaymentDate = entity.getNextSavingsPaymentDate();
        this.maturityMonths = entity.getMaturityMonths();
        this.outgoingTransferAllowed = entity.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL;
        this.depositAllowed = entity.getAccountType() != AccountType.TIME_DEPOSIT;
    }

    public String getAccountTypeName() {
        return accountType == null ? null : accountType.getDisplayName();
    }

    @Override
    public String toString() {
        return "AccountResponseDto{" +
                "account='" + account + '\'' +
                ", amount=" + amount +
                ", name='" + name + '\'' +
                ", accountType=" + accountType +
                '}';
    }
}

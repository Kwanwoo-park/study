package spring.study.account.component;

import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountType;
import spring.study.member.entity.Member;

import java.time.LocalDate;

/** Validated product terms. Persistence and funding locks belong to AccountService. */
public record AccountOpening(AccountType type, String sourceNumber, long initialAmount,
                             Integer paymentDay, Integer termMonths) {
    public static AccountOpening from(AccountCreateRequestDto request) {
        AccountType type = request == null || request.getAccountType() == null
                ? AccountType.DEPOSIT_WITHDRAWAL : request.getAccountType();
        return switch (type) {
            case DEPOSIT_WITHDRAWAL -> new AccountOpening(type, null, 0, null, null);
            case INSTALLMENT_SAVINGS -> {
                validateSavingsRequest(request);
                yield new AccountOpening(type, request.getSavingsSourceAccount(), request.getMonthlySavingsAmount(),
                        request.getMonthlySavingsDay(), null);
            }
            case TIME_DEPOSIT -> {
                validateTimeDeposit(request);
                yield new AccountOpening(type, request.getTimeDepositSourceAccount(), request.getTimeDepositAmount(),
                        null, request.getMaturityMonths());
            }
        };
    }

    public Account create(String number, Member member, Account source) {
        Account account = Account.builder()
                .account(number)
                .amount(0L)
                .name(type.getDefaultAccountName())
                .accountType(type)
                .member(member)
                .build();

        LocalDate openingDate = account.getOpenedAt().toLocalDate();
        if (type == AccountType.INSTALLMENT_SAVINGS) {
            account.configureAutoSavings(source, initialAmount, paymentDay, openingDate);
        } else if (type == AccountType.TIME_DEPOSIT) {
            account.setDepositTerm(termMonths);
        }
        return account;
    }

    public String selectionRequired() {
        return type == AccountType.INSTALLMENT_SAVINGS ? "적금 자동이체에 사용할 입출금 계좌를 선택해주세요"
                : "예금 원금을 출금할 입출금 계좌를 선택해주세요";
    }

    public String invalidSource() {
        return type == AccountType.INSTALLMENT_SAVINGS ? "본인의 활성 입출금 계좌만 자동이체 계좌로 선택할 수 있습니다"
                : "본인의 활성 입출금 계좌만 예금 출금 계좌로 선택할 수 있습니다";
    }

    public void validateSource(Account source, Member member) {
        if (!source.isActiveCheckingFor(member)) throw new IllegalArgumentException(invalidSource());
        if (source.getAmount() < initialAmount) {
            throw new IllegalArgumentException(type == AccountType.INSTALLMENT_SAVINGS
                    ? "선택한 입출금 계좌의 잔액이 적금 납입 금액보다 부족합니다"
                    : "선택한 입출금 계좌의 잔액이 예금 금액보다 부족합니다");
        }
    }

    private static void validateSavingsRequest(AccountCreateRequestDto requestDto) {
        if (requestDto.getMonthlySavingsAmount() == null || requestDto.getMonthlySavingsAmount() < 10_000L) {
            throw new IllegalArgumentException("적금 월 납입액은 1만원 이상이어야 합니다");
        } else if (requestDto.getMonthlySavingsDay() == null || requestDto.getMonthlySavingsDay() < 1 || requestDto.getMonthlySavingsDay() > 31) {
            throw new IllegalArgumentException("적금 자동이체일은 1일부터 31일 사이로 선택해주세요");
        } else if (!Boolean.TRUE.equals(requestDto.getAutoTerminationAcknowledged())) {
            throw new IllegalArgumentException("3일 내 미납 시 적금 계좌가 자동 해지된다는 내용에 동의해주세요");
        }
    }

    private static void validateTimeDeposit(AccountCreateRequestDto requestDto) {
        if (requestDto.getTimeDepositAmount() == null || requestDto.getTimeDepositAmount() < 10_000L) {
            throw new IllegalArgumentException("예금 금액은 1만원 이상이어야 합니다");
        } else if (requestDto.getMaturityMonths() == null || requestDto.getMaturityMonths() < 1 || requestDto.getMaturityMonths() > 24) {
            throw new IllegalArgumentException("예금 만기 기간은 1개월부터 24개월까지 선택할 수 있습니다");
        }
    }
}

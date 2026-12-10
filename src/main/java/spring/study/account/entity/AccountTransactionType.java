package spring.study.account.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AccountTransactionType {
    TRANSFER("이체"),
    DEPOSIT("입금"),
    WITHDRAWAL("출금"),
    PAYMENT("결제"),
    REFUND("환불"),
    FEE("수수료"),
    CANCEL("취소 반대 거래"),
    INTEREST("이자"),
    TERMINATION("해지 정산"),
    SAVINGS_PAYMENT("적금 납입"),
    TIME_DEPOSIT_OPENING("예금 개설 입금");

    private final String label;
}

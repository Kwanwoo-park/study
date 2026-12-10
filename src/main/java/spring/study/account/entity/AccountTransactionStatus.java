package spring.study.account.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AccountTransactionStatus {
    COMPLETED("완료"),
    PENDING("대기"),
    FAILED("실패"),
    CANCELED("취소");

    private final String label;
}

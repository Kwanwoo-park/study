package spring.study.admin.dto;

import java.time.LocalDateTime;
import java.util.List;

public record Audit(LocalDateTime at, int checked, int count, List<Difference> differences) {
    public record Difference(String lastDigits, long balance, long ledger) {}
}

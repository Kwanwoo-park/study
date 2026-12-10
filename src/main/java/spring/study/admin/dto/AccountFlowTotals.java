package spring.study.admin.dto;

import java.math.BigDecimal;

public record AccountFlowTotals(BigDecimal betweenAccounts, BigDecimal inflow, BigDecimal outflow) {
}

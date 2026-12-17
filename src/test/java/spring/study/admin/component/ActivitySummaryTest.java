package spring.study.admin.component;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ActivitySummaryTest {
    @Test
    void repeatedRequestsCountOnlyOnceAndReturnUsesYesterdayAsDenominator() {
        var stats = new ActivitySummary();
        var today = LocalDate.of(2026, 12, 17);
        stats.visit(today.minusDays(14), 8, "board");
        stats.visit(today.minusDays(1), 1, "board");
        stats.visit(today.minusDays(1), 2, "todo");
        stats.visit(today, 1, "board");
        stats.visit(today, 1, "board");
        stats.visit(today, 3, "todo");
        stats.visit(today, 4, "todo");
        assertThat(stats.snapshot()).hasSize(2);
        var row = stats.snapshot().get(0);
        assertThat(row.members()).isEqualTo(3);
        assertThat(row.returning()).isOne();
        assertThat(row.returnPercent()).isEqualTo(50);
        assertThat(row.usage()).containsEntry("board", 33L).containsEntry("todo", 67L);
    }
}

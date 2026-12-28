package spring.study.studio.activity;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityHistoryTest {
    @Test void currentStreakSurvivesUntilMidnightAndDuplicatesDoNotCountTwice() {
        LocalDate today = LocalDate.of(2028, 3, 1);
        List<LocalDate> days = List.of(today.minusDays(5), today.minusDays(1), today.minusDays(2), today.minusDays(2));
        assertThat(ActivityHistory.streak(days, today)).isEqualTo(new ActivityHistory.Streak(2, 2));
        assertThat(ActivityHistory.streak(days, today.plusDays(1))).isEqualTo(new ActivityHistory.Streak(0, 2));
        assertThat(ActivityHistory.streak(List.of(), today)).isEqualTo(new ActivityHistory.Streak(0, 0));
    }
}

package spring.study.todo.entity;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public enum TodoFrequency {
    DAILY(1), WEEKLY(7);

    private final int days;

    TodoFrequency(int days) {
        this.days = days;
    }

    /** First occurrence after the given one, on or after the earliest allowed date. */
    public LocalDate next(LocalDate occurrence, LocalDate earliest) {
        long elapsed = ChronoUnit.DAYS.between(occurrence, earliest);
        long intervals = Math.max(1, (elapsed + days - 1) / days);
        LocalDate next = occurrence.plusDays(intervals * days);
        return next.getYear() <= 9999 ? next : null;
    }
}
